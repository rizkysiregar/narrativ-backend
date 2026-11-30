package com.rizkysiregar.narrativ.social.internal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SocialQueriesImplTest {

    @Mock
    private UserBlockRepository userBlockRepository;
    @Mock
    private FollowRepository followRepository;

    @InjectMocks
    private SocialQueriesImpl queries;

    @Test
    void delegatesTheBlockAndFollowQueriesToTheRepositories() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        Pageable page = PageRequest.of(0, 50);
        when(userBlockRepository.existsBetween(a, b)).thenReturn(true);
        when(userBlockRepository.findRelatedUserIds(a)).thenReturn(List.of(b));
        when(followRepository.existsActiveFollow(a, b)).thenReturn(true);
        when(followRepository.findActiveFollowerIdsByFollowedId(a, page)).thenReturn(List.of(b));
        when(followRepository.findActiveFollowerIdsByFollowedIdAfter(a, b, page)).thenReturn(List.of());
        when(followRepository.findFollowedIdsAmong(a, List.of(b))).thenReturn(List.of(b));
        when(followRepository.countByFollowedId(a)).thenReturn(3L);
        when(followRepository.countByFollowerId(a)).thenReturn(4L);

        assertThat(queries.existsBetween(a, b)).isTrue();
        assertThat(queries.findRelatedUserIds(a)).containsExactly(b);
        assertThat(queries.existsActiveFollow(a, b)).isTrue();
        assertThat(queries.findActiveFollowerIdsByFollowedId(a, page)).containsExactly(b);
        assertThat(queries.findActiveFollowerIdsByFollowedIdAfter(a, b, page)).isEmpty();
        assertThat(queries.findFollowedIdsAmong(a, List.of(b))).containsExactly(b);
        assertThat(queries.countByFollowedId(a)).isEqualTo(3L);
        assertThat(queries.countByFollowerId(a)).isEqualTo(4L);
    }
}
