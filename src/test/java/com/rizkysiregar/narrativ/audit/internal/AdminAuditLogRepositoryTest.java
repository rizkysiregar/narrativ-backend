package com.rizkysiregar.narrativ.audit.internal;

import com.rizkysiregar.narrativ.support.PostgresRepositoryTest;
import com.rizkysiregar.narrativ.support.RepositoryTestData;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class AdminAuditLogRepositoryTest extends PostgresRepositoryTest {

    @Autowired
    private AdminAuditLogRepository repository;
    @Autowired
    private TestEntityManager em;

    @Test
    void findsTheUsernamesOfTheGivenAdminsOnly() {
        RepositoryTestData data = new RepositoryTestData(em);
        UserEntity ani = data.user("ani_admin");
        UserEntity budi = data.user("budi_admin");
        data.user("someone_else");

        List<AdminAuditLogRepository.AdminName> names =
                repository.findAdminNames(List.of(ani.getId(), budi.getId(), UUID.randomUUID()));

        assertThat(names)
                .extracting(AdminAuditLogRepository.AdminName::getId, AdminAuditLogRepository.AdminName::getUsername)
                .containsExactlyInAnyOrder(tuple(ani.getId(), "ani_admin"), tuple(budi.getId(), "budi_admin"));
    }
}
