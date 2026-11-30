package com.rizkysiregar.narrativ.notification.internal;

import com.rizkysiregar.narrativ.notification.internal.NotificationBroadcastEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface NotificationBroadcastRepository extends JpaRepository<NotificationBroadcastEntity, UUID>, JpaSpecificationExecutor<NotificationBroadcastEntity> {

    /** Claims a queued broadcast for the sender; 0 when somebody else already did (a redelivery), so it never goes out twice. */
    @Modifying(clearAutomatically = true)
    @Query("UPDATE NotificationBroadcastEntity b SET b.status = com.rizkysiregar.narrativ.notification.internal.BroadcastStatus.SENDING "
            + "WHERE b.id = :id AND b.status = com.rizkysiregar.narrativ.notification.internal.BroadcastStatus.QUEUED")
    int claim(@Param("id") UUID id);
}
