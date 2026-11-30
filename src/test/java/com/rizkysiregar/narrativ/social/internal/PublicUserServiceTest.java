package com.rizkysiregar.narrativ.social.internal;

import com.rizkysiregar.narrativ.user.internal.UserRepository;
import com.rizkysiregar.narrativ.user.ProfileImageUrlResolver;
import com.rizkysiregar.narrativ.user.ProfileImageUrlResolver;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import org.springframework.http.HttpStatus;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.user.internal.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.rizkysiregar.narrativ.user.PublicUserDTO;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Root;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;

@ExtendWith(MockitoExtension.class)
class PublicUserServiceTest {
    @Mock
    private UserRepository userRepository;
    @Mock
    private UserBlockRepository userBlockRepository;
    @Mock
    private ProfileImageUrlResolver profileImageUrlResolver;

    @InjectMocks
    private PublicUserService publicUserService;

    @Test
    void testGetUserById_Success() {
        // Arrange
        UUID id = UUID.randomUUID();
        UserEntity user = new UserEntity();
        user.setId(id);
        user.setUsername("john");
        user.setEmail("john@example.com");
        user.setFirstName("John");
        user.setLastName("Doe");
        user.setPhoneNumber("123");
        user.setProfileImage("img.png");

        when(userRepository.findActiveById(id)).thenReturn(Optional.of(user));
        when(profileImageUrlResolver.resolve("img.png")).thenReturn("https://cdn/img.png");

        // Act
        PublicUserDTO dto = publicUserService.getUserById(id.toString(), UUID.randomUUID());

        // Assert
        assertNotNull(dto);
        assertEquals(id.toString(), dto.id());
        assertEquals("john", dto.username());
        assertEquals("John Doe", dto.fullName());
        assertEquals("https://cdn/img.png", dto.profileImageUrl());
    }

    @Test
    void testGetUserById_NotFound() {
        // Arrange
        UUID id = UUID.randomUUID();
        when(userRepository.findActiveById(id)).thenReturn(Optional.empty());

        // Act & Assert
        BusinessException ex = assertThrows(BusinessException.class, () -> publicUserService.getUserById(id.toString(), UUID.randomUUID()));
        assertEquals("Oops, the data you are looking for was not found.", ex.getMessage());
    }

    @Test
    void getUserByUsername_FindsTheActiveUser() {
        UUID id = UUID.randomUUID();
        UserEntity user = new UserEntity();
        user.setId(id);
        user.setUsername("john");
        user.setFirstName("John");
        user.setLastName("Doe");
        when(userRepository.findActiveByUsername("John")).thenReturn(Optional.of(user));

        PublicUserDTO dto = publicUserService.getUserByUsername("John", UUID.randomUUID());

        assertEquals(id.toString(), dto.id());
        assertEquals("john", dto.username());
    }

    @Test
    void getUserByUsername_NotFound_WhenMissingOrBlocked() {
        UUID viewer = UUID.randomUUID();
        UserEntity blocked = new UserEntity();
        blocked.setId(UUID.randomUUID());
        blocked.setUsername("blocked");
        when(userRepository.findActiveByUsername("ghost")).thenReturn(Optional.empty());
        when(userRepository.findActiveByUsername("blocked")).thenReturn(Optional.of(blocked));
        when(userBlockRepository.existsBetween(viewer, blocked.getId())).thenReturn(true);

        BusinessException missing = assertThrows(BusinessException.class, () -> publicUserService.getUserByUsername("ghost", viewer));
        BusinessException hidden = assertThrows(BusinessException.class, () -> publicUserService.getUserByUsername("blocked", viewer));
        assertEquals(HttpStatus.NOT_FOUND, missing.getHttpStatus());
        assertEquals(HttpStatus.NOT_FOUND, hidden.getHttpStatus());
    }

    @Test
    void testGetUserById_InvalidUUID() {
        // Act & Assert
        BusinessException ex = assertThrows(BusinessException.class, () -> publicUserService.getUserById("invalid-uuid", UUID.randomUUID()));
        assertEquals("Sorry, we could not process your data. Please check your input.", ex.getMessage());
    }

    @Test
    void testSearch_Success() {
        // Arrange
        UserSearchRequest request = new UserSearchRequest("john");
        Pageable pageable = PageRequest.of(0, 10);

        UserEntity user = new UserEntity();
        user.setId(UUID.randomUUID());
        user.setUsername("johnny");
        user.setEmail("johnny@example.com");
        user.setFirstName("John");
        user.setLastName("Doe");

        PageImpl<UserEntity> page = new PageImpl<>(java.util.List.of(user), pageable, 1);
        when(userRepository.findAll((org.springframework.data.jpa.domain.Specification<UserEntity>) any(), eq(pageable))).thenReturn(page);

        // Act
        PaginatedResponse<PublicUserDTO> result = publicUserService.search(request, UUID.randomUUID(), pageable);

        // Assert
        assertNotNull(result);
        assertEquals(1, result.getTotalElements());
        assertEquals("johnny", result.getContent().get(0).username());
    }

    @Test
    void testSearch_NotFound() {
        // Arrange
        UserSearchRequest request = new UserSearchRequest("someone");
        Pageable pageable = PageRequest.of(0, 10);
        when(userRepository.findAll((org.springframework.data.jpa.domain.Specification<UserEntity>) any(), eq(pageable))).thenReturn(Page.empty(pageable));

        // Act & Assert
        BusinessException ex = assertThrows(BusinessException.class, () -> publicUserService.search(request, UUID.randomUUID(), pageable));
        assertEquals("Oops, the data you are looking for was not found.", ex.getMessage());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testSearch_matchesPercentAndUnderscoreLiterally() {
        Pageable pageable = PageRequest.of(0, 10);
        when(userRepository.findAll((org.springframework.data.jpa.domain.Specification<UserEntity>) any(), eq(pageable)))
                .thenReturn(Page.empty(pageable));
        assertThrows(BusinessException.class, () -> publicUserService.search(new UserSearchRequest("50%_Off"), UUID.randomUUID(), pageable));

        ArgumentCaptor<org.springframework.data.jpa.domain.Specification<UserEntity>> captor =
                ArgumentCaptor.forClass(org.springframework.data.jpa.domain.Specification.class);
        verify(userRepository).findAll(captor.capture(), eq(pageable));
        CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_DEEP_STUBS);
        Root<UserEntity> root = mock(Root.class, RETURNS_DEEP_STUBS);
        captor.getValue().toPredicate(root, mock(CriteriaQuery.class), cb);

        verify(cb).like(ArgumentMatchers.<Expression<String>>any(), eq("%50\\%\\_off%"), eq('\\'));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testSearch_withoutAUsernameDoesNotFilterOnIt() {
        Pageable pageable = PageRequest.of(0, 10);
        when(userRepository.findAll((org.springframework.data.jpa.domain.Specification<UserEntity>) any(), eq(pageable)))
                .thenReturn(Page.empty(pageable));
        assertThrows(BusinessException.class, () -> publicUserService.search(new UserSearchRequest("  "), UUID.randomUUID(), pageable));

        ArgumentCaptor<org.springframework.data.jpa.domain.Specification<UserEntity>> captor =
                ArgumentCaptor.forClass(org.springframework.data.jpa.domain.Specification.class);
        verify(userRepository).findAll(captor.capture(), eq(pageable));
        CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_DEEP_STUBS);
        Root<UserEntity> root = mock(Root.class, RETURNS_DEEP_STUBS);
        captor.getValue().toPredicate(root, mock(CriteriaQuery.class), cb);

        verify(cb, never()).like(ArgumentMatchers.<Expression<String>>any(), anyString(), anyChar());
    }

    @Test
    void searchUsers_passesTheTermAndItsPatternsAndAnswersAPage() {
        UUID viewerId = UUID.randomUUID();
        UserEntity user = new UserEntity();
        user.setId(UUID.randomUUID());
        user.setUsername("rizkysiregar");
        user.setFirstName("Rizky");
        user.setLastName("Siregar");
        when(userRepository.searchActive("rizky_s", "%rizky!_s%", "rizky!_s%", viewerId, PageRequest.of(1, 5)))
                .thenReturn(new PageImpl<>(java.util.List.of(user), PageRequest.of(1, 5), 6));

        PaginatedResponse<PublicUserDTO> result = publicUserService.searchUsers(" Rizky_S ", viewerId, 1, 5);

        assertEquals("rizkysiregar", result.getContent().get(0).username());
        assertEquals(6, result.getTotalElements());
        assertEquals(1, result.getPageNumber());
    }

    @Test
    void searchUsers_noMatchIsAnEmptyPageNotA404() {
        UUID viewerId = UUID.randomUUID();
        when(userRepository.searchActive(eq("nobody"), anyString(), anyString(), eq(viewerId), any()))
                .thenReturn(Page.empty(PageRequest.of(0, 20)));

        PaginatedResponse<PublicUserDTO> result = publicUserService.searchUsers("nobody", viewerId, 0, 20);

        assertTrue(result.getContent().isEmpty());
        assertTrue(result.isLast());
    }

    @Test
    void searchUsers_aTermOfOneLetterIsABadRequest() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> publicUserService.searchUsers("r", UUID.randomUUID(), 0, 20));
        assertEquals(org.springframework.http.HttpStatus.BAD_REQUEST, ex.getHttpStatus());
        verify(userRepository, never()).searchActive(any(), any(), any(), any(), any());
    }
}
