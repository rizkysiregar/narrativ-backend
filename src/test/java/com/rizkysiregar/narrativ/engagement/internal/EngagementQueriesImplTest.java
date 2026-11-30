package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.CommentAdminCriteria;
import com.rizkysiregar.narrativ.engagement.entity.CommentEntity;
import com.rizkysiregar.narrativ.post.ModerationStatus;
import com.rizkysiregar.narrativ.post.PostCountDTO;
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

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EngagementQueriesImplTest {

    @Mock
    private LikeRepository likeRepository;
    @Mock
    private CommentRepository commentRepository;

    @InjectMocks
    private EngagementQueriesImpl queries;

    private final Pageable pageable = PageRequest.of(0, 10);

    @Test
    void answersTheCountsPerPostAsMapsAndTheLikedPostsAsASet() {
        UUID viewer = UUID.randomUUID();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        when(likeRepository.countByPostIds(List.of(a, b))).thenReturn(List.of(new PostCountDTO(a, 3)));
        when(commentRepository.countByPostIds(List.of(a, b), viewer)).thenReturn(List.of(new PostCountDTO(a, 1), new PostCountDTO(b, 7)));
        when(likeRepository.findLikedPostIds(viewer, List.of(a, b))).thenReturn(List.of(b));

        assertThat(queries.likeCountsByPost(List.of(a, b))).isEqualTo(Map.of(a, 3L));
        assertThat(queries.commentCountsByPost(List.of(a, b), viewer)).isEqualTo(Map.of(a, 1L, b, 7L));
        assertThat(queries.likedPostIds(viewer, List.of(a, b))).isEqualTo(Set.of(b));
    }

    @Test
    void delegatesTheSingleLookupsToTheRepositories() {
        UUID id = UUID.randomUUID();
        CommentEntity comment = CommentEntity.builder().id(id).build();
        when(commentRepository.findById(id)).thenReturn(Optional.of(comment));
        when(likeRepository.countByPostId(id)).thenReturn(4L);
        when(commentRepository.countByPostId(id)).thenReturn(6L);
        when(likeRepository.existsByUserIdAndPostId(id, id)).thenReturn(true);

        assertThat(queries.findCommentById(id)).containsSame(comment);
        assertThat(queries.countLikesOfPost(id)).isEqualTo(4L);
        assertThat(queries.countCommentsOfPost(id)).isEqualTo(6L);
        assertThat(queries.hasLiked(id, id)).isTrue();
    }

    // ------------------------------------------------------------ the admin list

    @SuppressWarnings("unchecked")
    private Specification<CommentEntity> specificationOf(CommentAdminCriteria criteria) {
        when(commentRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(Page.empty(pageable));
        queries.searchCommentsForAdmin(criteria, pageable);
        ArgumentCaptor<Specification<CommentEntity>> spec = ArgumentCaptor.forClass(Specification.class);
        verify(commentRepository).findAll(spec.capture(), eq(pageable));
        return spec.getValue();
    }

    @Test
    void searchCommentsForAdmin_withoutFiltersAddsNoConditionAndABlankKeywordIsIgnored() {
        CriteriaBuilder cb = SpecificationProbe.criteriaBuilder();

        Predicate[] conditions = SpecificationProbe.conditionsOf(
                specificationOf(new CommentAdminCriteria(null, null, null, " ")), cb);

        assertEquals(0, conditions.length);
    }

    @Test
    @SuppressWarnings("unchecked")
    void searchCommentsForAdmin_everyFilterBecomesOneCondition() {
        UUID postId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        CriteriaBuilder cb = SpecificationProbe.criteriaBuilder();

        Predicate[] conditions = SpecificationProbe.conditionsOf(
                specificationOf(new CommentAdminCriteria(postId, authorId, ModerationStatus.TAKEN_DOWN, "50%_rude")), cb);

        assertEquals(4, conditions.length);
        verify(cb).equal(any(), eq(postId));
        verify(cb).equal(any(), eq(authorId));
        verify(cb).equal(any(), eq(ModerationStatus.TAKEN_DOWN));
        // the keyword reaches the LIKE with its wildcards escaped, never as a pattern of its own
        verify(cb).like(any(Expression.class), eq("%50\\%\\_rude%"), eq('\\'));
    }
}
