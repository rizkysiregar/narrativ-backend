package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.EngagementType;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.Serializer;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer;
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What goes over the wire is a contract with every consumer of the topic, today and later: plain JSON, no Java class
 * names, ISO timestamps. This pins it, with the serializer configured as KafkaConfig does.
 */
class EngagementEventSerializationTest {

    private final EngagementEvent event = new EngagementEvent(
            UUID.fromString("11111111-1111-1111-1111-111111111111"), EngagementType.LIKED,
            UUID.fromString("22222222-2222-2222-2222-222222222222"),
            UUID.fromString("33333333-3333-3333-3333-333333333333"),
            UUID.fromString("44444444-4444-4444-4444-444444444444"),
            Instant.parse("2026-11-28T10:15:30Z"));

    private DelegatingByTypeSerializer serializer() {
        JacksonJsonSerializer<EngagementEvent> json = new JacksonJsonSerializer<>();
        json.setAddTypeInfo(false);
        Map<Class<?>, Serializer<?>> delegates = Map.of(EngagementEvent.class, json, byte[].class, new ByteArraySerializer());
        return new DelegatingByTypeSerializer(delegates);
    }

    @Test
    void theEventIsPlainJsonWithoutJavaTypeInformation() {
        byte[] bytes = serializer().serialize("topic", event);
        String json = new String(bytes, StandardCharsets.UTF_8);

        assertTrue(json.contains("\"eventId\":\"11111111-1111-1111-1111-111111111111\""), json);
        assertTrue(json.contains("\"type\":\"LIKED\""), json);
        assertTrue(json.contains("\"postId\":\"22222222-2222-2222-2222-222222222222\""), json);
        assertTrue(json.contains("\"occurredAt\":\"2026-11-28T10:15:30Z\""), json);
        assertFalse(json.contains("com.rizkysiregar"), json);
    }

    @Test
    void whatTheProducerWritesTheConsumerReadsBack() {
        byte[] bytes = serializer().serialize("topic", event);

        try (JacksonJsonDeserializer<EngagementEvent> deserializer = new JacksonJsonDeserializer<>(EngagementEvent.class)) {
            deserializer.addTrustedPackages("com.rizkysiregar.narrativ.engagement.internal");
            deserializer.setUseTypeHeaders(false);
            assertEquals(event, deserializer.deserialize("topic", bytes));
        }
    }

    @Test
    void rawBytesForTheDeadLetterTopicPassThroughUntouched() {
        byte[] garbage = "{not json at all".getBytes(StandardCharsets.UTF_8);

        assertArrayEquals(garbage, serializer().serialize("topic.dlt", garbage));
    }
}
