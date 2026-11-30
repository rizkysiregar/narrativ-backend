package com.rizkysiregar.narrativ.notification.internal;

import com.rizkysiregar.narrativ.notification.internal.UserDeviceEntity;
import com.rizkysiregar.narrativ.notification.internal.BroadcastAudience;
import com.rizkysiregar.narrativ.notification.internal.BroadcastStatus;
import com.rizkysiregar.narrativ.notification.internal.UserDeviceRepository;
import com.rizkysiregar.narrativ.notification.FirebaseNotificationService;
import com.rizkysiregar.narrativ.notification.FirebaseNotificationService.DeliveryResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BroadcastDispatcherTest {

    @Mock
    private UserDeviceRepository deviceRepository;
    @Mock
    private FirebaseNotificationService notificationService;
    @InjectMocks
    private BroadcastDispatcher dispatcher;

    private static List<UserDeviceEntity> devices(int count) {
        return IntStream.range(0, count).mapToObj(i -> {
            UserDeviceEntity device = new UserDeviceEntity();
            device.setId(UUID.randomUUID());
            device.setUserId(UUID.randomUUID());
            return device;
        }).toList();
    }

    @Test
    void anAudienceWithoutDevicesSendsNothing() {
        when(deviceRepository.findBroadcastPage(any(), any(), any(Pageable.class))).thenReturn(List.of());

        BroadcastDispatcher.Outcome outcome = dispatcher.dispatch(BroadcastAudience.ALL, "t", "b");

        assertEquals(new BroadcastDispatcher.Outcome(0, 0, 0), outcome);
        verify(notificationService, never()).sendToDevices(any(), any(), any());
    }

    @Test
    void aShortPageIsTheLastOne() {
        List<UserDeviceEntity> page = devices(3);
        when(deviceRepository.findBroadcastPage(any(), eq(BroadcastAudience.WEB.platforms()), any(Pageable.class))).thenReturn(page);
        when(notificationService.sendToDevices(page, "t", "b")).thenReturn(new DeliveryResult(2, 1, 0));

        BroadcastDispatcher.Outcome outcome = dispatcher.dispatch(BroadcastAudience.WEB, "t", "b");

        assertEquals(new BroadcastDispatcher.Outcome(2, 1, 0), outcome);
        verify(deviceRepository, times(1)).findBroadcastPage(any(), any(), any(Pageable.class));
    }

    @Test
    void aFullPageIsFollowedByTheNextOneAfterItsLastDeviceAndTheCountsAdd() {
        List<UserDeviceEntity> first = devices(BroadcastDispatcher.PAGE_SIZE);
        List<UserDeviceEntity> second = devices(5);
        UUID lastOfFirst = first.get(first.size() - 1).getId();
        when(deviceRepository.findBroadcastPage(any(), any(), any(Pageable.class))).thenReturn(first, second);
        when(notificationService.sendToDevices(eq(first), any(), any())).thenReturn(new DeliveryResult(BroadcastDispatcher.PAGE_SIZE - 4, 3, 1));
        when(notificationService.sendToDevices(eq(second), any(), any())).thenReturn(new DeliveryResult(5, 0, 0));

        BroadcastDispatcher.Outcome outcome = dispatcher.dispatch(BroadcastAudience.ALL, "t", "b");

        assertEquals(new BroadcastDispatcher.Outcome(BroadcastDispatcher.PAGE_SIZE + 1, 3, 1), outcome);
        ArgumentCaptor<UUID> after = ArgumentCaptor.forClass(UUID.class);
        verify(deviceRepository, times(2)).findBroadcastPage(after.capture(), any(), any(Pageable.class));
        assertEquals(lastOfFirst, after.getAllValues().get(1));
    }

    @Test
    void theStatusFollowsTheCounts() {
        assertEquals(BroadcastStatus.SENT, new BroadcastDispatcher.Outcome(10, 2, 0).status());
        assertEquals(BroadcastStatus.SENT, new BroadcastDispatcher.Outcome(0, 0, 0).status());
        assertEquals(BroadcastStatus.PARTIAL, new BroadcastDispatcher.Outcome(10, 0, 1).status());
        assertEquals(BroadcastStatus.FAILED, new BroadcastDispatcher.Outcome(0, 0, 4).status());
    }
}
