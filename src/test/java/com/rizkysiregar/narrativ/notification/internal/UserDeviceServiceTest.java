package com.rizkysiregar.narrativ.notification.internal;

import com.rizkysiregar.narrativ.notification.internal.UserDeviceEntity;
import com.rizkysiregar.narrativ.notification.internal.RegisterDeviceRequest;
import com.rizkysiregar.narrativ.notification.internal.UserDeviceRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserDeviceServiceTest {

    @Mock
    private UserDeviceRepository userDeviceRepository;

    @InjectMocks
    private UserDeviceService service;

    private final UUID userId = UUID.randomUUID();

    private UserDeviceEntity device(UUID owner) {
        UserDeviceEntity device = new UserDeviceEntity();
        device.setUserId(owner);
        device.setPushToken("token");
        device.setActive(true);
        return device;
    }

    private RegisterDeviceRequest request(String platform) {
        RegisterDeviceRequest request = new RegisterDeviceRequest();
        request.setPushToken("token");
        request.setPlatform(platform);
        request.setDeviceId("device-1");
        request.setAppVersion("1.2.3");
        request.setOsVersion("14");
        request.setDeviceModel("Pixel");
        request.setLocale("id-ID");
        request.setTimezone("Asia/Jakarta");
        return request;
    }

    private UserDeviceEntity savedDevice() {
        ArgumentCaptor<UserDeviceEntity> saved = ArgumentCaptor.forClass(UserDeviceEntity.class);
        verify(userDeviceRepository).save(saved.capture());
        return saved.getValue();
    }

    // registerOrUpdatedDevice

    @Test
    void registersANewDeviceWithEveryFieldFromTheRequest() {
        when(userDeviceRepository.findByPushToken("token")).thenReturn(Optional.empty());

        service.registerOrUpdatedDevice(userId, request("android"));

        UserDeviceEntity saved = savedDevice();
        assertEquals(userId, saved.getUserId());
        assertEquals("token", saved.getPushToken());
        assertEquals("device-1", saved.getDeviceId());
        assertEquals("1.2.3", saved.getAppVersion());
        assertEquals("14", saved.getOsVersion());
        assertEquals("Pixel", saved.getDeviceModel());
        assertEquals("id-ID", saved.getLocale());
        assertEquals("Asia/Jakarta", saved.getTimezone());
        assertTrue(saved.isActive());
        assertNotNull(saved.getLastSeenAt());
    }

    @Test
    void storesThePlatformInUpperCase() {
        when(userDeviceRepository.findByPushToken("token")).thenReturn(Optional.empty());

        service.registerOrUpdatedDevice(userId, request("ios"));

        assertEquals("IOS", savedDevice().getPlatform());
    }

    @Test
    void updatesTheExistingRowInsteadOfCreatingASecondOne() {
        UserDeviceEntity existing = device(userId);
        existing.setAppVersion("0.9");
        when(userDeviceRepository.findByPushToken("token")).thenReturn(Optional.of(existing));

        service.registerOrUpdatedDevice(userId, request("android"));

        assertSame(existing, savedDevice());
        assertEquals("1.2.3", existing.getAppVersion());
    }

    @Test
    void movesTheTokenToTheUserWhoRegistersItNow() {
        // same phone, different account: pushes must follow the new owner
        UserDeviceEntity existing = device(UUID.randomUUID());
        when(userDeviceRepository.findByPushToken("token")).thenReturn(Optional.of(existing));

        service.registerOrUpdatedDevice(userId, request("android"));

        assertEquals(userId, savedDevice().getUserId());
    }

    @Test
    void reactivatesADeviceThatWasSwitchedOff() {
        UserDeviceEntity existing = device(userId);
        existing.setActive(false);
        when(userDeviceRepository.findByPushToken("token")).thenReturn(Optional.of(existing));

        service.registerOrUpdatedDevice(userId, request("android"));

        assertTrue(savedDevice().isActive());
    }

    // deactivateDevice(pushToken)

    @Test
    void deactivatesAnyDeviceByItsToken() {
        UserDeviceEntity device = device(UUID.randomUUID());
        when(userDeviceRepository.findByPushToken("token")).thenReturn(Optional.of(device));

        service.deactivateDevice("token");

        assertFalse(device.isActive());
        assertNotNull(device.getUpdateAt());
        verify(userDeviceRepository).save(device);
    }

    @Test
    void deactivatingAnUnknownTokenByItselfSavesNothing() {
        when(userDeviceRepository.findByPushToken("token")).thenReturn(Optional.empty());

        service.deactivateDevice("token");

        verify(userDeviceRepository, never()).save(org.mockito.ArgumentMatchers.any());
    }

    // deactivateDevice(userId, pushToken)

    @Test
    void deactivatesTheCallersOwnDevice() {
        UserDeviceEntity device = device(userId);
        when(userDeviceRepository.findByPushToken("token")).thenReturn(Optional.of(device));

        service.deactivateDevice(userId, "token");

        assertFalse(device.isActive());
        assertNotNull(device.getUpdateAt());
        verify(userDeviceRepository).save(device);
    }

    @Test
    void ignoresATokenThatBelongsToSomeoneElse() {
        UserDeviceEntity device = device(UUID.randomUUID());
        when(userDeviceRepository.findByPushToken("token")).thenReturn(Optional.of(device));

        service.deactivateDevice(userId, "token");

        assertTrue(device.isActive());
        verify(userDeviceRepository, never()).save(device);
    }

    @Test
    void ignoresAnUnknownToken() {
        when(userDeviceRepository.findByPushToken("token")).thenReturn(Optional.empty());

        service.deactivateDevice(userId, "token");

        verify(userDeviceRepository, never()).save(org.mockito.ArgumentMatchers.any());
    }

    // removeAllDevices / getActiveDevice

    @Test
    void removesEveryDeviceOfTheUser() {
        service.removeAllDevices(userId);

        verify(userDeviceRepository).deleteByUserId(userId);
    }

    @Test
    void listsOnlyTheActiveDevicesOfTheUser() {
        List<UserDeviceEntity> active = List.of(device(userId));
        when(userDeviceRepository.findByUserIdAndIsActiveTrue(userId)).thenReturn(active);

        assertSame(active, service.getActiveDevice(userId));
    }
}
