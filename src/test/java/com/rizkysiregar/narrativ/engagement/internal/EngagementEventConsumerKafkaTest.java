package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.internal.KafkaConfig;
import com.rizkysiregar.narrativ.engagement.internal.EngagementEvent;
import com.rizkysiregar.narrativ.engagement.EngagementType;
import com.rizkysiregar.narrativ.engagement.internal.PostStatsProjector;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * The Kafka side of the engagement pipeline against a real in-JVM broker, on the real {@code kafka.yml}: what the
 * producer writes, what the consumer reads, how failures are retried and which events end up on the dead-letter
 * topic. The projector is a mock; its database work is not what is tested here.
 */
@SpringBootTest(properties = {
        // load kafka.yml only, not the whole application.yml with its database and Redis settings
        "spring.config.name=kafka",
        "KAFKA_BOOTSTRAP_SERVERS=${spring.embedded.kafka.brokers}",
        "KAFKA_CONSUMER_GROUP_ID=it",
        "KAFKA_TOPIC_ENGAGEMENT_EVENTS=it.engagement.events",
        "KAFKA_TOPIC_REPLICAS=1"
})
@EmbeddedKafka(partitions = 3)
class EngagementEventConsumerKafkaTest {

    @SpringBootConfiguration
    @ImportAutoConfiguration(KafkaAutoConfiguration.class)
    @Import({KafkaConfig.class, EngagementEventConsumer.class})
    static class TestApp {
    }

    @MockitoBean
    private PostStatsProjector projector;

    @Autowired
    private KafkaTemplate<String, Object> kafkaTemplate;
    @Autowired
    private EmbeddedKafkaBroker broker;
    @Value("${app.kafka.topics.engagement-events}")
    private String topic;

    private Consumer<String, byte[]> deadLetters;

    @BeforeEach
    void setUp() {
        reset(projector);
        Map<String, Object> props = KafkaTestUtils.consumerProps(broker, "dlt-reader-" + UUID.randomUUID(), false);
        props.put("auto.offset.reset", "earliest");
        deadLetters = new DefaultKafkaConsumerFactory<>(props, new StringDeserializer(), new ByteArrayDeserializer())
                .createConsumer();
        deadLetters.subscribe(List.of(topic + KafkaConfig.DLT_SUFFIX));
    }

    @AfterEach
    void tearDown() {
        deadLetters.close();
    }

    private EngagementEvent event(EngagementType type, UUID postId) {
        return new EngagementEvent(UUID.randomUUID(), type, postId, UUID.randomUUID(), UUID.randomUUID(), Instant.now());
    }

    private ConsumerRecord<String, byte[]> awaitDeadLetter(String key) {
        long deadline = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < deadline) {
            for (ConsumerRecord<String, byte[]> record : KafkaTestUtils.getRecords(deadLetters, Duration.ofMillis(500))) {
                if (key.equals(record.key())) {
                    return record;
                }
            }
        }
        throw new AssertionError("nothing arrived on the dead-letter topic for key " + key);
    }

    private static String header(ConsumerRecord<?, ?> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }

    @Test
    void anEventWrittenToTheTopicReachesTheProjectorIntact() {
        EngagementEvent sent = event(EngagementType.LIKED, UUID.randomUUID());

        kafkaTemplate.send(topic, sent.postId().toString(), sent);

        verify(projector, timeout(15_000)).apply(eq(sent));
    }

    @Test
    void theEventsOfOnePostAreProjectedInTheOrderTheyWereWritten() {
        UUID postId = UUID.randomUUID();
        List<EngagementEvent> sent = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            sent.add(event(i % 2 == 0 ? EngagementType.LIKED : EngagementType.UNLIKED, postId));
        }
        List<EngagementEvent> seen = new CopyOnWriteArrayList<>();
        doAnswer(invocation -> {
            seen.add(invocation.getArgument(0));
            return true;
        }).when(projector).apply(any());

        // same key, so the same partition: the order is the order of writing
        sent.forEach(e -> kafkaTemplate.send(topic, postId.toString(), e));

        verify(projector, timeout(20_000).times(sent.size())).apply(any());
        assertThat(seen).containsExactlyElementsOf(sent);
    }

    @Test
    void aTemporaryFailureIsRetriedAndTheEventThenSucceedsWithoutReachingTheDeadLetterTopic() {
        EngagementEvent sent = event(EngagementType.COMMENTED, UUID.randomUUID());
        doThrow(new IllegalStateException("database is restarting"))
                .doThrow(new IllegalStateException("database is restarting"))
                .doReturn(true)
                .when(projector).apply(eq(sent));

        kafkaTemplate.send(topic, sent.postId().toString(), sent);

        verify(projector, timeout(20_000).times(3)).apply(eq(sent));
        // the topic is shared with the other tests, so look only for this post's key
        List<String> parkedKeys = new ArrayList<>();
        KafkaTestUtils.getRecords(deadLetters, Duration.ofSeconds(2)).forEach(record -> parkedKeys.add(record.key()));
        assertThat(parkedKeys).doesNotContain(sent.postId().toString());
    }

    @Test
    void anEventThatCanNeverBeProjectedSkipsTheRetriesAndIsParkedOnTheDeadLetterTopic() {
        EngagementEvent sent = event(EngagementType.REPORTED, UUID.randomUUID());
        doThrow(new IllegalArgumentException("Incomplete engagement event")).when(projector).apply(eq(sent));

        kafkaTemplate.send(topic, sent.postId().toString(), sent);

        ConsumerRecord<String, byte[]> parked = awaitDeadLetter(sent.postId().toString());
        // not retried: a retry could not have helped
        verify(projector, times(1)).apply(eq(sent));
        assertThat(new String(parked.value(), StandardCharsets.UTF_8)).contains(sent.eventId().toString());
        assertThat(header(parked, KafkaHeaders.DLT_ORIGINAL_TOPIC)).isEqualTo(topic);
        assertThat(header(parked, KafkaHeaders.DLT_EXCEPTION_MESSAGE)).contains("Incomplete engagement event");
    }

    @Test
    void anEventThatKeepsFailingIsParkedOnTheDeadLetterTopicAfterTheLastRetry() {
        EngagementEvent sent = event(EngagementType.LIKED, UUID.randomUUID());
        doThrow(new IllegalStateException("database is down")).when(projector).apply(eq(sent));

        kafkaTemplate.send(topic, sent.postId().toString(), sent);

        ConsumerRecord<String, byte[]> parked = awaitDeadLetter(sent.postId().toString());
        // the first try and the three retries
        verify(projector, times(1 + KafkaConfig.MAX_RETRIES)).apply(eq(sent));
        assertThat(header(parked, KafkaHeaders.DLT_EXCEPTION_MESSAGE)).contains("database is down");
    }

    @Test
    void anUnreadableMessageIsParkedUntouchedAndDoesNotBlockTheEventsBehindIt() {
        UUID postId = UUID.randomUUID();
        byte[] garbage = "{this is not an engagement event".getBytes(StandardCharsets.UTF_8);
        EngagementEvent valid = event(EngagementType.LIKED, postId);

        try (KafkaProducer<String, byte[]> raw = new KafkaProducer<>(
                KafkaTestUtils.producerProps(broker), new StringSerializer(), new ByteArraySerializer())) {
            raw.send(new ProducerRecord<>(topic, postId.toString(), garbage));
            raw.flush();
        }
        // same key, same partition: this one sits right behind the unreadable message
        kafkaTemplate.send(topic, postId.toString(), valid);

        ConsumerRecord<String, byte[]> parked = awaitDeadLetter(postId.toString());
        assertThat(parked.value()).isEqualTo(garbage);
        verify(projector, timeout(15_000)).apply(eq(valid));
        // the unreadable one never reached the projector: exactly one call, for the valid event
        verify(projector, times(1)).apply(any());
    }
}
