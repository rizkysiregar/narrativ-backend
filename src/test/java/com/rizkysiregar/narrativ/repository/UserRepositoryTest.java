package com.rizkysiregar.narrativ.repository;

import com.rizkysiregar.narrativ.support.RepositoryTestData;
import com.rizkysiregar.narrativ.support.PostgresRepositoryTest;
import com.rizkysiregar.narrativ.model.entity.UserEntity;
import com.rizkysiregar.narrativ.model.enums.Role;
import com.rizkysiregar.narrativ.common.util.SearchTerm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserRepositoryTest extends PostgresRepositoryTest {

    @Autowired
    private UserRepository userRepository;
    @Autowired
    private TestEntityManager em;

    private RepositoryTestData data;
    private UserEntity budi;

    @BeforeEach
    void setUp() {
        data = new RepositoryTestData(em);
        budi = data.user("Budi_S");
    }

    private UserEntity named(String username, String first, String last) {
        UserEntity user = data.user(username);
        user.setFirstName(first);
        user.setLastName(last);
        return em.persistAndFlush(user);
    }

    private List<String> search(String raw, UUID viewer) {
        SearchTerm term = SearchTerm.of(raw);
        Page<UserEntity> page = userRepository.searchActive(term.value(), term.containsPattern(), term.prefixPattern(), viewer, PageRequest.of(0, 20));
        return page.getContent().stream().map(UserEntity::getUsername).toList();
    }

    // ------------------------------------------------------------------ lookups ignore case

    @Test
    void usernameAndEmailLookupsIgnoreCase() {
        assertEquals(budi.getId(), userRepository.findByUsername("budi_s").orElseThrow().getId());
        assertEquals(budi.getId(), userRepository.findByUsername("BUDI_S").orElseThrow().getId());
        assertEquals(budi.getId(), userRepository.findByEmail("BUDI_S@MAIL.COM").orElseThrow().getId());
        assertEquals(Optional.empty(), userRepository.findByUsername("nobody"));
    }

    @Test
    void twoUsernamesThatDifferOnlyInCaseCannotBothExist() {
        UserEntity clash = new UserEntity();
        clash.setUsername("BUDI_s");
        clash.setEmail("other@mail.com");
        clash.setPassword("hash");
        clash.setFirstName("A");
        clash.setLastName("B");

        assertThrows(DataIntegrityViolationException.class, () -> userRepository.saveAndFlush(clash));
    }

    @Test
    void anActiveLookupSkipsBannedAndDeletedUsers() {
        UserEntity banned = data.bannedUser("banned");
        UserEntity gone = data.deletedUser("gone_one");

        assertTrue(userRepository.findActiveByUsername("BUDI_S").isPresent());
        assertTrue(userRepository.findActiveById(budi.getId()).isPresent());
        assertTrue(userRepository.findActiveByUsername("banned").isEmpty());
        assertTrue(userRepository.findActiveById(banned.getId()).isEmpty());
        assertTrue(userRepository.findActiveByUsername("gone_one").isEmpty());
        assertTrue(userRepository.findActiveById(gone.getId()).isEmpty());
        // the plain lookups still find them: a login or a ban needs the row whatever its state
        assertTrue(userRepository.findByUsername("banned").isPresent());
    }

    @Test
    void aTakenUsernameOrEmailIsOnlyTakenByAnotherUser() {
        UserEntity other = data.user("other_one");

        assertTrue(userRepository.existsByUsernameAndIdNot("BUDI_S", other.getId()));
        assertFalse(userRepository.existsByUsernameAndIdNot("BUDI_S", budi.getId()), "one's own name is not taken");
        assertTrue(userRepository.existsByEmailAndIdNot("Budi_S@mail.com", other.getId()));
        assertFalse(userRepository.existsByEmailAndIdNot("budi_s@mail.com", budi.getId()));
        assertFalse(userRepository.existsByUsernameAndIdNot("free_name", other.getId()));
    }

    @Test
    void adminsAreCountedWithoutTheDeletedOnes() {
        UserEntity admin = data.user("admin_one");
        admin.setRole(Role.ADMIN);
        em.persistAndFlush(admin);
        UserEntity deletedAdmin = data.deletedUser("admin_gone");
        deletedAdmin.setRole(Role.ADMIN);
        em.persistAndFlush(deletedAdmin);

        assertEquals(1, userRepository.countByRoleAndIsDeletedFalse(Role.ADMIN));
        assertEquals(1, userRepository.countByRoleAndIsDeletedFalse(Role.USER));
    }

    @Test
    void profilePicturesStillInUseAreReportedEvenForBannedAndDeletedUsers() {
        budi.setProfileImage("pics/budi.jpg");
        em.persistAndFlush(budi);
        UserEntity banned = data.bannedUser("banned");
        banned.setProfileImage("pics/banned.jpg");
        em.persistAndFlush(banned);

        List<String> inUse = userRepository.findReferencedProfileImages(List.of("pics/budi.jpg", "pics/banned.jpg", "pics/orphan.jpg"));

        assertEquals(List.of("pics/banned.jpg", "pics/budi.jpg"), inUse.stream().sorted().toList());
    }

    // ------------------------------------------------------------------ people search

    @Test
    void searchRanksTheExactUsernameFirstThenPrefixesThenTheRestShorterNamesFirst() {
        UserEntity viewer = data.user("viewer");
        named("sribudi", "Sri", "Wati");             // contains "budi" in the middle
        named("budiman", "Pak", "Man");              // starts with "budi"
        named("budi", "Budi", "Exact");              // exactly "budi"
        named("xyz_one", "Budi", "Hartono");         // only the name matches, and it starts with the term
        named("lastofall", "Joko", "Budiyanto");     // only the name matches, in the middle

        List<String> found = search("budi", viewer.getId());

        // the user created in setUp ("Budi_S") also starts with "budi"; the rest is in the order described above
        assertEquals(List.of("budi", "Budi_S", "budiman", "xyz_one", "sribudi", "lastofall"), found);
    }

    @Test
    void searchMatchesAFullNameAcrossFirstAndLastName() {
        UserEntity viewer = data.user("viewer");
        named("jokow", "Joko", "Widodo");

        assertEquals(List.of("jokow"), search("joko wid", viewer.getId()));
    }

    @Test
    void searchTreatsPercentUnderscoreAndBangAsPlainCharacters() {
        UserEntity viewer = data.user("viewer");
        named("plainname", "Plain", "Name");
        named("under_score", "Under", "Score");

        assertEquals(List.of("under_score"), search("r_s", viewer.getId()));
        assertTrue(search("%%", viewer.getId()).isEmpty(), "% is not a wildcard that matches everyone");
        assertTrue(search("p_a", viewer.getId()).isEmpty());
    }

    @Test
    void searchLeavesOutBannedDeletedAndBlockedPeopleInEitherDirection() {
        UserEntity viewer = data.user("viewer");
        named("found_one", "Found", "One");
        data.bannedUser("found_banned");
        data.deletedUser("found_gone");
        UserEntity blockedByViewer = data.user("found_blkbyme");
        UserEntity blockingViewer = data.user("found_blkme");
        data.block(viewer, blockedByViewer);
        data.block(blockingViewer, viewer);

        assertEquals(List.of("found_one"), search("found", viewer.getId()));
    }

    @Test
    void searchReportsTheTotalAcrossPages() {
        UserEntity viewer = data.user("viewer");
        for (int i = 0; i < 5; i++) {
            data.user("match" + i);
        }
        SearchTerm term = SearchTerm.of("match");

        Page<UserEntity> page = userRepository.searchActive(term.value(), term.containsPattern(), term.prefixPattern(),
                viewer.getId(), PageRequest.of(1, 2));

        assertEquals(5, page.getTotalElements());
        assertEquals(List.of("match2", "match3"), page.getContent().stream().map(UserEntity::getUsername).toList());
    }
}
