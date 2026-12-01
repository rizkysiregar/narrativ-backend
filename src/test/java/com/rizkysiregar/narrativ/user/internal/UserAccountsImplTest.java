package com.rizkysiregar.narrativ.user.internal;

import com.rizkysiregar.narrativ.user.entity.UserEntity;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Root;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyChar;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserAccountsImplTest {

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private UserAccountsImpl userAccounts;

    private final Pageable pageable = PageRequest.of(0, 10);

    @SuppressWarnings("unchecked")
    private Specification<UserEntity> specificationOfFindActive(String usernameContains, Set<UUID> excluded) {
        when(userRepository.findAll(ArgumentMatchers.<Specification<UserEntity>>any(), eq(pageable)))
                .thenReturn(Page.empty(pageable));
        userAccounts.findActive(usernameContains, excluded, pageable);
        ArgumentCaptor<Specification<UserEntity>> captor = ArgumentCaptor.forClass(Specification.class);
        verify(userRepository).findAll(captor.capture(), eq(pageable));
        return captor.getValue();
    }

    @Test
    @SuppressWarnings("unchecked")
    void findActive_matchesPercentAndUnderscoreLiterally() {
        Specification<UserEntity> specification = specificationOfFindActive("50%_Off", Set.of());
        CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_DEEP_STUBS);

        specification.toPredicate(mock(Root.class, RETURNS_DEEP_STUBS), mock(CriteriaQuery.class), cb);

        verify(cb).like(ArgumentMatchers.<Expression<String>>any(), eq("%50\\%\\_off%"), eq('\\'));
    }

    @Test
    @SuppressWarnings("unchecked")
    void findActive_withoutAUsernameDoesNotFilterOnIt() {
        Specification<UserEntity> specification = specificationOfFindActive("  ", Set.of());
        CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_DEEP_STUBS);

        specification.toPredicate(mock(Root.class, RETURNS_DEEP_STUBS), mock(CriteriaQuery.class), cb);

        verify(cb, never()).like(ArgumentMatchers.<Expression<String>>any(), anyString(), anyChar());
    }

    @Test
    @SuppressWarnings("unchecked")
    void findActive_leavesOutTheExcludedUsersOnlyWhenThereAreAny() {
        UUID blocked = UUID.randomUUID();
        Root<UserEntity> root = mock(Root.class, RETURNS_DEEP_STUBS);
        CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_DEEP_STUBS);

        specificationOfFindActive(null, Set.of(blocked)).toPredicate(root, mock(CriteriaQuery.class), cb);

        verify(root.get("id")).in(Set.of(blocked));
        verify(cb).not(any());
    }

    @Test
    void delegatesTheLookupsToTheRepository() {
        UUID id = UUID.randomUUID();
        UserEntity user = new UserEntity();
        when(userRepository.findById(id)).thenReturn(Optional.of(user));
        when(userRepository.findActiveById(id)).thenReturn(Optional.of(user));
        when(userRepository.findActiveByUsername("budi")).thenReturn(Optional.of(user));
        when(userRepository.findAllById(List.of(id))).thenReturn(List.of(user));
        when(userRepository.getReferenceById(id)).thenReturn(user);
        when(userRepository.findReferencedProfileImages(List.of("k"))).thenReturn(List.of("k"));
        when(userRepository.searchActive("b", "%b%", "b%", id, pageable)).thenReturn(Page.empty(pageable));
        when(userRepository.findByUsername("budi")).thenReturn(Optional.of(user));
        when(userRepository.findByEmail("b@mail.com")).thenReturn(Optional.of(user));
        when(userRepository.findByGoogleId("g-1")).thenReturn(Optional.of(user));
        when(userRepository.existsByEmailAndIdNot("b@mail.com", id)).thenReturn(true);
        when(userRepository.save(user)).thenReturn(user);

        assertThat(userAccounts.findById(id)).containsSame(user);
        assertThat(userAccounts.findActiveById(id)).containsSame(user);
        assertThat(userAccounts.findActiveByUsername("budi")).containsSame(user);
        assertThat(userAccounts.findAllById(List.of(id))).containsExactly(user);
        assertThat(userAccounts.getReferenceById(id)).isSameAs(user);
        assertThat(userAccounts.findReferencedProfileImages(List.of("k"))).containsExactly("k");
        assertThat(userAccounts.searchActive("b", "%b%", "b%", id, pageable)).isEmpty();
        assertThat(userAccounts.findByUsername("budi")).containsSame(user);
        assertThat(userAccounts.findByEmail("b@mail.com")).containsSame(user);
        assertThat(userAccounts.findByGoogleId("g-1")).containsSame(user);
        assertThat(userAccounts.existsByEmailAndIdNot("b@mail.com", id)).isTrue();
        assertThat(userAccounts.save(user)).isSameAs(user);
    }
}
