package com.rizkysiregar.narrativ.notification.internal;

import com.rizkysiregar.narrativ.support.RepositoryTestData;
import com.rizkysiregar.narrativ.support.PostgresRepositoryTest;
import com.rizkysiregar.narrativ.notification.internal.UserDeviceEntity;
import com.rizkysiregar.narrativ.notification.internal.BroadcastAudience;
import org.springframework.data.domain.PageRequest;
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

    private UserDeviceEntity device(UUID userId, String platform, String token) {
        return em.persistAndFlush(UserDeviceEntity.builder().userId(userId).platform(platform).pushToken(token).isActive(true).build());
    }

    @Test
    void aBroadcastPageHasOnlyActiveDevicesOfActiveUsersOnTheAudiencePlatforms() {
        RepositoryTestData data = new RepositoryTestData(em);
        UUID ani = data.user("ani").getId();
        UUID banned = data.bannedUser("banned").getId();
        UUID deleted = data.deletedUser("gone").getId();
        device(ani, "ANDROID", "ani-phone");
        device(ani, "WEB", "ani-web");
        device(ani, "ANDROID", "ani-off").setActive(false);
        em.flush();
        device(banned, "ANDROID", "banned-phone");
        device(deleted, "ANDROID", "deleted-phone");

        List<UserDeviceEntity> everybody = deviceRepository.findBroadcastPage(new UUID(0L, 0L),
                BroadcastAudience.ALL.platforms(), PageRequest.of(0, 50));
        List<UserDeviceEntity> androidOnly = deviceRepository.findBroadcastPage(new UUID(0L, 0L),
                BroadcastAudience.ANDROID.platforms(), PageRequest.of(0, 50));

        assertEquals(List.of("ani-phone", "ani-web"), everybody.stream().map(UserDeviceEntity::getPushToken).sorted().toList());
        assertEquals(List.of("ani-phone"), androidOnly.stream().map(UserDeviceEntity::getPushToken).toList());
    }

    @Test
    void aBroadcastPageResumesAfterTheGivenDeviceInIdOrder() {
        RepositoryTestData data = new RepositoryTestData(em);
        UUID ani = data.user("ani2").getId();
        for (int i = 0; i < 5; i++) {
            device(ani, "ANDROID", "t-" + i);
        }

        List<UserDeviceEntity> first = deviceRepository.findBroadcastPage(new UUID(0L, 0L), BroadcastAudience.ALL.platforms(), PageRequest.of(0, 2));
        List<UserDeviceEntity> second = deviceRepository.findBroadcastPage(first.get(1).getId(), BroadcastAudience.ALL.platforms(), PageRequest.of(0, 2));
        List<UserDeviceEntity> third = deviceRepository.findBroadcastPage(second.get(1).getId(), BroadcastAudience.ALL.platforms(), PageRequest.of(0, 2));

        assertEquals(2, first.size());
        assertEquals(2, second.size());
        assertEquals(1, third.size());
        assertEquals(5, java.util.stream.Stream.of(first, second, third).flatMap(List::stream).map(UserDeviceEntity::getId).distinct().count());
    }
}
