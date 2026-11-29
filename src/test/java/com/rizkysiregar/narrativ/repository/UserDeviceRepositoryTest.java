package com.rizkysiregar.narrativ.repository;

import com.rizkysiregar.narrativ.model.entity.UserDeviceEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserDeviceRepositoryTest extends PostgresRepositoryTest {

    @Autowired
    private UserDeviceRepository deviceRepository;
    @Autowired
    private TestEntityManager em;

    private UserDeviceEntity device(UUID userId, String token, boolean active) {
        return em.persistAndFlush(UserDeviceEntity.builder().userId(userId).platform("ANDROID").pushToken(token).isActive(active).build());
    }

    @Test
    void aDeviceIsFoundByItsPushToken() {
        UUID user = UUID.randomUUID();
        device(user, "token-1", true);

        assertEquals(user, deviceRepository.findByPushToken("token-1").orElseThrow().getUserId());
        assertTrue(deviceRepository.findByPushToken("unknown").isEmpty());
    }

    @Test
    void aPushTokenCanBelongToOnlyOneRow() {
        device(UUID.randomUUID(), "shared-token", true);

        assertThrows(DataIntegrityViolationException.class, () -> deviceRepository.saveAndFlush(
                UserDeviceEntity.builder().userId(UUID.randomUUID()).platform("IOS").pushToken("shared-token").isActive(true).build()));
    }

    @Test
    void theActiveDevicesOfAUserExcludeSwitchedOffOnesAndOtherUsers() {
        UUID user = UUID.randomUUID();
        device(user, "on-1", true);
        device(user, "on-2", true);
        device(user, "off", false);
        device(UUID.randomUUID(), "someone-else", true);

        List<UserDeviceEntity> active = deviceRepository.findByUserIdAndIsActiveTrue(user);

        assertEquals(List.of("on-1", "on-2"), active.stream().map(UserDeviceEntity::getPushToken).sorted().toList());
    }

    @Test
    void deletingAUsersDevicesReportsHowManyWentAndKeepsOtherUsers() {
        UUID user = UUID.randomUUID();
        device(user, "a", true);
        device(user, "b", false);
        device(UUID.randomUUID(), "c", true);

        assertEquals(2, deviceRepository.deleteByUserId(user));

        assertTrue(deviceRepository.findByPushToken("a").isEmpty());
        assertTrue(deviceRepository.findByPushToken("c").isPresent());
    }
}
