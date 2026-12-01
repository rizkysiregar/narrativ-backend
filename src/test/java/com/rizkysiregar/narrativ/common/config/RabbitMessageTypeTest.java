package com.rizkysiregar.narrativ.common.config;

import com.rizkysiregar.narrativ.engagement.events.PostLikedEvent;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.support.converter.MessageConverter;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The JSON converter writes the Java class name into the {@code __TypeId__} header. A {@code @RabbitListener} with a
 * typed parameter must read the body by that parameter type, not by the header, so a message published before a
 * class moved to another package (still queued during a deploy) is read by the new class. This guards the package
 * moves of the Spring Modulith migration (docs/modulith-migration.md, D24).
 */
class RabbitMessageTypeTest {

    private final MessageConverter converter = new RabbitMQConfig().messageConverter();

    @Test
    void readsTheBodyByTheListenerParameterTypeWhenTheTypeHeaderNamesAClassThatNoLongerExists() {
        UUID postId = UUID.randomUUID();
        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        properties.setHeader("__TypeId__", "com.rizkysiregar.narrativ.old.location.PostLikedEvent");
        // what the listener adapter sets for a @RabbitListener method parameter
        properties.setInferredArgumentType(PostLikedEvent.class);
        String body = "{\"postId\":\"" + postId + "\",\"likerUsername\":\"rizky\"}";

        Object converted = converter.fromMessage(new Message(body.getBytes(StandardCharsets.UTF_8), properties));

        assertThat(converted).isInstanceOf(PostLikedEvent.class);
        PostLikedEvent event = (PostLikedEvent) converted;
        assertThat(event.getPostId()).isEqualTo(postId);
        assertThat(event.getLikerUsername()).isEqualTo("rizky");
    }
}
