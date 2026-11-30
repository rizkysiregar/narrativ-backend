package com.rizkysiregar.narrativ.post.internal;

import com.rizkysiregar.narrativ.common.util.AdminDates;
import com.rizkysiregar.narrativ.post.MediaType;
import com.rizkysiregar.narrativ.post.ModerationStatus;
import com.rizkysiregar.narrativ.post.PostAdminCriteria;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.post.entity.PostMediaEntity;
import com.rizkysiregar.narrativ.support.SpecificationProbe;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PostQueriesImplTest {

    @Mock
    private PostCrudRepository postCrudRepository;
    @Mock
    private PostMediaRepository postMediaRepository;

    @InjectMocks
    private PostQueriesImpl queries;

    private final Pageable pageable = PageRequest.of(0, 10);

    @Test
    void delegatesTheLookupsToTheRepositories() {
        UUID id = UUID.randomUUID();
        PostEntity post = PostEntity.builder().id(id).build();
        PostMediaEntity media = PostMediaEntity.builder().postId(id).build();
        when(postCrudRepository.findById(id)).thenReturn(Optional.of(post));
        when(postCrudRepository.findInteractableById(id)).thenReturn(Optional.of(post));
        when(postCrudRepository.existsInteractableById(id)).thenReturn(true);
        when(postCrudRepository.findAuthorIdById(id)).thenReturn(Optional.of(id));
        when(postCrudRepository.getReferenceById(id)).thenReturn(post);
        when(postMediaRepository.findByPostIdOrderByPositionAsc(id)).thenReturn(List.of(media));
        when(postMediaRepository.findByPostIdInOrderByPostIdAscPositionAsc(List.of(id))).thenReturn(List.of(media));

        assertThat(queries.findById(id)).containsSame(post);
        assertThat(queries.findInteractableById(id)).containsSame(post);
        assertThat(queries.existsInteractableById(id)).isTrue();
        assertThat(queries.findAuthorIdById(id)).contains(id);
        assertThat(queries.getReferenceById(id)).isSameAs(post);
        assertThat(queries.findMediaOfPost(id)).containsExactly(media);
        assertThat(queries.findMediaOfPosts(List.of(id))).containsExactly(media);
    }

    // ------------------------------------------------------------ the admin list

    @SuppressWarnings("unchecked")
    private Specification<PostEntity> specificationOf(PostAdminCriteria criteria) {
        when(postCrudRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(Page.empty(pageable));
        queries.searchForAdmin(criteria, pageable);
        ArgumentCaptor<Specification<PostEntity>> spec = ArgumentCaptor.forClass(Specification.class);
        verify(postCrudRepository).findAll(spec.capture(), eq(pageable));
        return spec.getValue();
    }

    private static PostAdminCriteria criteria(UUID author, MediaType type, Boolean hasMedia, ModerationStatus status,
                                              Boolean deleted, String keyword, LocalDateTime from, LocalDateTime before) {
        return new PostAdminCriteria(author, type, hasMedia, status, deleted, keyword, from, before);
    }

    @Test
    void searchForAdmin_withoutFiltersAddsNoConditionAndABlankKeywordIsIgnored() {
        CriteriaBuilder cb = SpecificationProbe.criteriaBuilder();

        Predicate[] conditions = SpecificationProbe.conditionsOf(
                specificationOf(criteria(null, null, null, null, null, "  ", null, null)), cb);

        assertEquals(0, conditions.length);
    }

    @Test
    @SuppressWarnings("unchecked")
    void searchForAdmin_everyFilterBecomesOneCondition() {
        UUID authorId = UUID.randomUUID();
        CriteriaBuilder cb = SpecificationProbe.criteriaBuilder();

        Predicate[] conditions = SpecificationProbe.conditionsOf(specificationOf(criteria(authorId, MediaType.VIDEO, true,
                ModerationStatus.TAKEN_DOWN, false, "50%_off",
                AdminDates.startInclusive(LocalDate.of(2026, 11, 1)), AdminDates.endExclusive(LocalDate.of(2026, 11, 7)))), cb);

        // author, media type, has media, moderation status, deleted, keyword, from, to
        assertEquals(8, conditions.length);
        verify(cb).equal(any(), eq(authorId));
        verify(cb).equal(any(), eq(MediaType.VIDEO));
        verify(cb).equal(any(), eq(ModerationStatus.TAKEN_DOWN));
        verify(cb).isFalse(any());
        verify(cb, never()).not(any());
        verify(cb).greaterThanOrEqualTo(any(Expression.class), eq(AdminDates.startInclusive(LocalDate.of(2026, 11, 1))));
        verify(cb).lessThan(any(Expression.class), eq(AdminDates.endExclusive(LocalDate.of(2026, 11, 7))));
        // the keyword reaches the LIKE with its wildcards escaped, never as a pattern of its own
        verify(cb).like(any(Expression.class), eq("%50\\%\\_off%"), eq('\\'));
    }

    @Test
    void searchForAdmin_postsWithoutMediaAndDeletedOnesUseTheOppositeConditions() {
        CriteriaBuilder cb = SpecificationProbe.criteriaBuilder();

        Predicate[] conditions = SpecificationProbe.conditionsOf(
                specificationOf(criteria(null, null, false, null, true, null, null, null)), cb);

        assertEquals(2, conditions.length);
        verify(cb).not(any());
        verify(cb).isTrue(any());
        verify(cb, never()).isFalse(any());
    }
}
