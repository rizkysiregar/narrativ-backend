package com.rizkysiregar.narrativ.repository;

import com.rizkysiregar.narrativ.model.entity.NotificationBroadcastEntity;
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
    @Query("UPDATE NotificationBroadcastEntity b SET b.status = com.rizkysiregar.narrativ.model.enums.BroadcastStatus.SENDING "
            + "WHERE b.id = :id AND b.status = com.rizkysiregar.narrativ.model.enums.BroadcastStatus.QUEUED")
    int claim(@Param("id") UUID id);
}
