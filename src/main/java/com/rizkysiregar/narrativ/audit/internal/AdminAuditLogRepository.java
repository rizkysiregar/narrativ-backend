package com.rizkysiregar.narrativ.audit.internal;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
public interface AdminAuditLogRepository extends JpaRepository<AdminAuditLogEntity, UUID>, JpaSpecificationExecutor<AdminAuditLogEntity> {

    /**
     * The usernames of the given admins, for the audit list. A read-only look at the users table, so the audit module
     * depends on no other module and every module may write audit entries (D18 in docs/modulith-migration.md).
     * {@code ids} must not be empty.
     */
    @Query(value = "SELECT u.id AS id, u.username AS username FROM users u WHERE u.id IN (:ids)", nativeQuery = true)
    List<AdminName> findAdminNames(@Param("ids") Collection<UUID> ids);

    interface AdminName {
        UUID getId();

        String getUsername();
    }
}
