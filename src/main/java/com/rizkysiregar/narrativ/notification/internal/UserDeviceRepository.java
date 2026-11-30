package com.rizkysiregar.narrativ.notification.internal;

import com.rizkysiregar.narrativ.notification.internal.UserDeviceEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;
import java.util.Collection;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserDeviceRepository extends JpaRepository<UserDeviceEntity, UUID> {
    Optional<UserDeviceEntity> findByPushToken(String pushToken);
    List<UserDeviceEntity> findByUserIdAndIsActiveTrue(UUID userId);
    void deleteByPushToken(String pushToken);

    /**
     * The next page of devices a broadcast goes to, in id order after {@code after}: active devices of the given
     * platforms whose owner is active (not banned, not deleted).
     */
    @Query("SELECT d FROM UserDeviceEntity d WHERE d.isActive = true AND d.id > :after AND d.platform IN :platforms "
            + "AND EXISTS (SELECT 1 FROM users u WHERE u.id = d.userId AND u.isDeleted = false "
            + "AND u.status = com.rizkysiregar.narrativ.user.UserStatus.ACTIVE) ORDER BY d.id")
    List<UserDeviceEntity> findBroadcastPage(@Param("after") UUID after, @Param("platforms") Collection<String> platforms,
                                             Pageable pageable);

    @Modifying
    @Query("DELETE FROM UserDeviceEntity d WHERE d.userId = :userId")
    int deleteByUserId(@Param("userId") UUID userId);
}
