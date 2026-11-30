package com.rizkysiregar.narrativ.notification.internal;

import com.rizkysiregar.narrativ.support.PostgresRepositoryTest;
import com.rizkysiregar.narrativ.notification.internal.NotificationTemplateEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.data.domain.PageRequest;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NotificationTemplateRepositoryTest extends PostgresRepositoryTest {

    @Autowired
    private NotificationTemplateRepository templates;
    @Autowired
    private TestEntityManager em;

    private NotificationTemplateEntity template(String code, String category, String mode, boolean active) {
        NotificationTemplateEntity entity = new NotificationTemplateEntity();
        entity.setCode(code);
        entity.setTitle("title " + code);
        entity.setBody("body " + code);
        entity.setCategory(category);
        entity.setMode(mode);
        entity.setActive(active);
        return em.persistAndFlush(entity);
    }

    @Test
    void aTemplateIsFoundByCodeOnlyWhileItIsActive() {
        template("CASUAL_ON", "CASUAL", "STATIC", true);
        template("CASUAL_OFF", "CASUAL", "STATIC", false);

        assertTrue(templates.existsByCode("CASUAL_OFF"), "a switched off template still owns its code");
        assertTrue(templates.findByCodeAndIsActiveTrue("CASUAL_ON").isPresent());
        assertTrue(templates.findByCodeAndIsActiveTrue("CASUAL_OFF").isEmpty());
        assertFalse(templates.existsByCode("NOPE"));
    }

    @Test
    void activeTemplatesAreListedPerCategoryAndMode() {
        template("EVENT_ONE", "EVENT", "DIRECT", true);
        template("EVENT_TWO", "EVENT", "DIRECT", true);
        template("EVENT_OFF", "EVENT", "DIRECT", false);
        template("EVENT_STATIC", "EVENT", "STATIC", true);
        template("CASUAL_DIRECT", "CASUAL", "DIRECT", true);

        List<NotificationTemplateEntity> found = templates.findAllByCategoryAndModeAndIsActiveTrue("EVENT", "DIRECT");

        assertEquals(Set.of("EVENT_ONE", "EVENT_TWO"), found.stream().map(NotificationTemplateEntity::getCode).collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void theRandomCasualPickIsAlwaysAnActiveStaticCasualTemplate() {
        Set<UUID> eligible = new HashSet<>();
        eligible.add(template("CASUAL_A", "CASUAL", "STATIC", true).getId());
        eligible.add(template("CASUAL_B", "CASUAL", "STATIC", true).getId());
        template("CASUAL_OFF", "CASUAL", "STATIC", false);
        template("CASUAL_DIRECT", "CASUAL", "DIRECT", true);
        template("EVENT_STATIC", "EVENT", "STATIC", true);

        for (int i = 0; i < 20; i++) {
            List<NotificationTemplateEntity> picked = templates.findRandomCasual(PageRequest.of(0, 1));
            assertEquals(1, picked.size());
            assertTrue(eligible.contains(picked.get(0).getId()), "picked " + picked.get(0).getCode());
        }
    }

    @Test
    void withoutAnEligibleTemplateThereIsNothingToPick() {
        template("CASUAL_OFF", "CASUAL", "STATIC", false);

        assertTrue(templates.findRandomCasual(PageRequest.of(0, 1)).isEmpty());
    }
}
