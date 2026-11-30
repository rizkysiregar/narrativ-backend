package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.internal.EngagementEvent;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.Serializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.kafka.autoconfigure.DefaultKafkaProducerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;

import java.util.Map;

/**
 * Kafka topics, the value serializer and the error handling of the consumers. The connection and the (de)serializer
 * settings live in {@code kafka.yml}.
 */
@Configuration
public class KafkaConfig {

    /** The dead-letter topic of a topic is its name plus this suffix. */
    public static final String DLT_SUFFIX = ".dlt";

    // a failing event is tried 1 + 3 times, 1s, 2s and 4s apart, then it goes to the dead-letter topic
    public static final int MAX_RETRIES = 3;
    static final long RETRY_INITIAL_INTERVAL_MS = 1_000;
    static final double RETRY_MULTIPLIER = 2.0;
    static final long RETRY_MAX_INTERVAL_MS = 10_000;

    /**
     * Created at startup when missing (the brokers have auto-create off, so a typo in a topic name can never create a
     * stray topic). Partitions are the ceiling of consumer parallelism and cannot be reduced later; replicas follow
     * the cluster: 3 on the shared 3-broker cluster, 1 on a single local broker.
     */
    @Bean
    public NewTopic engagementEventsTopic(@Value("${app.kafka.topics.engagement-events}") String name,
                                          @Value("${app.kafka.topics.partitions:3}") int partitions,
                                          @Value("${app.kafka.topics.replicas:3}") int replicas) {
        return TopicBuilder.name(name).partitions(partitions).replicas(replicas).build();
    }

    /** Where events that could not be processed are parked, with the exception in the headers, for a human to look at. */
    @Bean
    public NewTopic engagementEventsDeadLetterTopic(@Value("${app.kafka.topics.engagement-events}") String name,
                                                    @Value("${app.kafka.topics.partitions:3}") int partitions,
                                                    @Value("${app.kafka.topics.replicas:3}") int replicas) {
        return TopicBuilder.name(name + DLT_SUFFIX).partitions(partitions).replicas(replicas).build();
    }

    /**
     * One producer for everything: an {@link EngagementEvent} goes out as JSON, and the raw bytes of a message that
     * could not even be deserialized go to the dead-letter topic untouched, so nothing is lost or re-encoded.
     */
    @Bean
    public DefaultKafkaProducerFactoryCustomizer valueSerializerByType() {
        return factory -> {
            JacksonJsonSerializer<EngagementEvent> json = new JacksonJsonSerializer<>();
            // no Java class name inside the message: consumers must not depend on our package names
            json.setAddTypeInfo(false);
            Map<Class<?>, Serializer<?>> delegates = Map.of(
                    EngagementEvent.class, json,
                    byte[].class, new ByteArraySerializer());
            @SuppressWarnings("unchecked")
            DefaultKafkaProducerFactory<Object, Object> typed = (DefaultKafkaProducerFactory<Object, Object>) factory;
            typed.setValueSerializerSupplier(() -> new DelegatingByTypeSerializer(delegates));
        };
    }

    /**
     * Applied to every listener container. A failure is retried in place with a growing pause, which holds up that
     * partition only briefly; after the last retry the event moves to {@code <topic>.dlt} and the container goes on
     * with the next one. A broken event (cannot be read, or incomplete) cannot succeed on a retry, so it skips them.
     */
    @Bean
    public DefaultErrorHandler kafkaErrorHandler(KafkaOperations<Object, Object> kafkaOperations) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafkaOperations,
                // partition -1: let the producer pick by the message key, so the dlt needs no matching partition count
                (record, exception) -> new TopicPartition(record.topic() + DLT_SUFFIX, -1));

        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(MAX_RETRIES);
        backOff.setInitialInterval(RETRY_INITIAL_INTERVAL_MS);
        backOff.setMultiplier(RETRY_MULTIPLIER);
        backOff.setMaxInterval(RETRY_MAX_INTERVAL_MS);

        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);
        // a message that cannot be deserialized is already not retried by default
        handler.addNotRetryableExceptions(IllegalArgumentException.class);
        return handler;
    }
}
