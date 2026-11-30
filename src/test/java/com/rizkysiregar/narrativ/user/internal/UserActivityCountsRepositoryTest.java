package com.rizkysiregar.narrativ.user.internal;

import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.social.internal.FollowEntity;
import com.rizkysiregar.narrativ.support.PostgresRepositoryTest;
import com.rizkysiregar.narrativ.support.RepositoryTestData;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Import(UserActivityCountsRepository.class)
class UserActivityCountsRepositoryTest extends PostgresRepositoryTest {

    @Autowired
    private UserActivityCountsRepository counts;
    @Autowired
    private TestEntityManager em;

    private void follow(UserEntity follower, UserEntity followed) {
        FollowEntity follow = new FollowEntity();
        follow.setFollower(follower);
        follow.setFollowed(followed);
        em.persistAndFlush(follow);
    }

    @Test
    void countsLivePostsAllCommentsAndBothSidesOfTheFollows() {
        RepositoryTestData data = new RepositoryTestData(em);
        UserEntity ani = data.user("ani");
        UserEntity budi = data.user("budi");
        PostEntity live = data.post(ani, "live");
        data.post(ani, "another live");
        data.deletedPost(ani, "deleted by the owner");
        data.post(budi, "somebody else's");
        data.comment(ani, live, "one");
        data.comment(budi, live, "from budi");
        data.comment(ani, live, "two");
        // ani has two followers and follows one person: the two directions must not be swapped
        UserEntity citra = data.user("citra");
        follow(budi, ani);
        follow(citra, ani);
        follow(ani, budi);

        UserActivityCountsRepository.Counts result = counts.countsOf(ani.getId());

        assertEquals(new UserActivityCountsRepository.Counts(2, 2, 2, 1), result);
    }
}
