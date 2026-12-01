package com.rizkysiregar.narrativ.metrics.internal;

import com.rizkysiregar.narrativ.moderation.ReportStatus;
import com.rizkysiregar.narrativ.support.RepositoryTestData;
import com.rizkysiregar.narrativ.support.PostgresRepositoryTest;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.post.entity.PostMediaEntity;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.post.MediaType;
import com.rizkysiregar.narrativ.user.UserStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Import(AdminMetricsRepository.class)
class AdminMetricsRepositoryTest extends PostgresRepositoryTest {

    @Autowired
    private AdminMetricsRepository metrics;
    @Autowired
    private TestEntityManager em;

    private RepositoryTestData data;
    // "now" of these tests: Sunday 29 November 2026, noon, so "this week" started Monday the 23rd
    private final LocalDateTime now = LocalDateTime.of(2026, 11, 29, 12, 0);
    private final LocalDateTime todayStart = LocalDateTime.of(2026, 11, 29, 0, 0);
    private final LocalDateTime weekStart = LocalDateTime.of(2026, 11, 23, 0, 0);
    private final LocalDateTime monthStart = LocalDateTime.of(2026, 11, 1, 0, 0);

    @BeforeEach
    void setUp() {
        data = new RepositoryTestData(em);
    }

    private UserEntity userCreatedAt(String username, LocalDateTime createdAt) {
        UserEntity user = new UserEntity();
        user.setUsername(username);
        user.setEmail(username + "@mail.com");
        user.setPassword("hash");
        user.setFirstName("First");
        user.setLastName("Last");
        user.setCreatedAt(createdAt);
        return em.persistAndFlush(user);
    }

    private void image(PostEntity post) {
        media(post, MediaType.IMAGE);
    }

    private void media(PostEntity post, MediaType type) {
        em.persistAndFlush(PostMediaEntity.builder().postId(post.getId()).position(0).mediaKey("k/" + post.getId() + type)
                .mediaType(type).createdAt(now).build());
    }

    // ------------------------------------------------------------------ users

    @Test
    void usersAreCountedByStateAndByHowRecentlyTheyJoined() {
        userCreatedAt("today_one", now);
        userCreatedAt("this_week", now.minusDays(3));
        userCreatedAt("this_month", now.minusDays(20));
        userCreatedAt("long_ago", now.minusDays(200));
        UserEntity banned = userCreatedAt("banned_one", now.minusDays(1));
        banned.setStatus(UserStatus.BANNED);
        em.persistAndFlush(banned);
        UserEntity deleted = userCreatedAt("deleted_one", now.minusDays(2));
        deleted.setDeleted(true);
        em.persistAndFlush(deleted);

        AdminMetricsRepository.UserCounts counts = metrics.userCounts(todayStart, weekStart, monthStart);

        assertEquals(6, counts.total());
        assertEquals(4, counts.active());
        assertEquals(1, counts.banned());
        assertEquals(1, counts.deleted());
        // today, then since Monday (today, 3 days ago, yesterday and 2 days ago), then since the 1st (those and 20 days ago)
        assertEquals(1, counts.newToday());
        assertEquals(4, counts.newThisWeek());
        assertEquals(5, counts.newThisMonth());
    }

    @Test
    void aBannedUserWhoWasAlsoDeletedIsCountedAsDeletedOnly() {
        UserEntity both = userCreatedAt("both_one", now);
        both.setStatus(UserStatus.BANNED);
        both.setDeleted(true);
        em.persistAndFlush(both);

        AdminMetricsRepository.UserCounts counts = metrics.userCounts(todayStart, weekStart, monthStart);

        assertEquals(0, counts.active());
        assertEquals(0, counts.banned());
        assertEquals(1, counts.deleted());
    }

    // ------------------------------------------------------------------ posts

    @Test
    void postsAreCountedByMediaStateAndRecency() {
        UserEntity author = userCreatedAt("author", now.minusDays(300));
        PostEntity withImage = data.post(author, "image", now);
        image(withImage);
        PostEntity withVideo = data.post(author, "video", now.minusDays(3));
        media(withVideo, MediaType.VIDEO);
        data.post(author, "text", now.minusDays(20));
        PostEntity taken = data.post(author, "taken down", now.minusDays(100));
        taken.setModerationStatus(com.rizkysiregar.narrativ.post.ModerationStatus.TAKEN_DOWN);
        em.persistAndFlush(taken);
        PostEntity deleted = data.post(author, "deleted", now.minusDays(100));
        deleted.setDeleted(true);
        em.persistAndFlush(deleted);

        AdminMetricsRepository.PostCounts counts = metrics.postCounts(todayStart, weekStart, monthStart);

        assertEquals(5, counts.total());
        assertEquals(1, counts.image());
        assertEquals(1, counts.video());
        assertEquals(3, counts.textOnly());
        assertEquals(3, counts.active());
        assertEquals(1, counts.takenDown());
        assertEquals(1, counts.deleted());
        assertEquals(1, counts.newToday());
        assertEquals(2, counts.newThisWeek());
        assertEquals(3, counts.newThisMonth());
    }

    // ------------------------------------------------------------------ growth

    @Test
    void rowsAreBucketedPerDayInTheAdminTimeZoneNotTheServerOne() {
        // the server stores UTC wall clock; in Jakarta (UTC+7) the 20:00 row is already the next calendar day
        userCreatedAt("evening_utc", LocalDateTime.of(2026, 11, 29, 20, 0));
        userCreatedAt("morning_utc", LocalDateTime.of(2026, 11, 29, 3, 0));
        userCreatedAt("next_day", LocalDateTime.of(2026, 11, 30, 3, 0));

        Map<LocalDate, Long> perDay = metrics.countPerBucket(GrowthSource.USERS, "day",
                LocalDateTime.of(2026, 11, 1, 0, 0), LocalDateTime.of(2026, 12, 31, 0, 0), "UTC", "Asia/Jakarta");

        assertEquals(new LinkedHashMap<>(Map.of(LocalDate.of(2026, 11, 29), 1L, LocalDate.of(2026, 11, 30), 2L)), perDay);
    }

    @Test
    void weeksStartOnMondayAndMonthsOnTheFirstAndEmptyBucketsAreLeftOut() {
        userCreatedAt("sunday_one", LocalDateTime.of(2026, 11, 29, 3, 0));     // Sunday the 29th: the week of Monday the 23rd
        userCreatedAt("monday_one", LocalDateTime.of(2026, 11, 30, 3, 0));     // Monday the 30th in Jakarta: the week of the 30th
        userCreatedAt("december_one", LocalDateTime.of(2026, 11, 30, 20, 0));  // 20:00 UTC is already 1 December in Jakarta
        userCreatedAt("october_one", LocalDateTime.of(2026, 10, 15, 3, 0));

        Map<LocalDate, Long> perWeek = metrics.countPerBucket(GrowthSource.USERS, "week",
                LocalDateTime.of(2026, 10, 1, 0, 0), LocalDateTime.of(2026, 12, 31, 0, 0), "UTC", "Asia/Jakarta");
        Map<LocalDate, Long> perMonth = metrics.countPerBucket(GrowthSource.USERS, "month",
                LocalDateTime.of(2026, 10, 1, 0, 0), LocalDateTime.of(2026, 12, 31, 0, 0), "UTC", "Asia/Jakarta");

        // no bucket for the weeks and months in between, where nothing happened
        assertEquals(Map.of(LocalDate.of(2026, 10, 12), 1L, LocalDate.of(2026, 11, 23), 1L, LocalDate.of(2026, 11, 30), 2L), perWeek);
        assertEquals(Map.of(LocalDate.of(2026, 10, 1), 1L, LocalDate.of(2026, 11, 1), 2L, LocalDate.of(2026, 12, 1), 1L), perMonth);
    }

    @Test
    void commentsAreCountedWhateverTheirState() {
        UserEntity author = data.user("commenter");
        PostEntity post = data.post(author, "a post");
        data.comment(author, post, "one");
        data.comment(author, post, "two");

        assertEquals(2, metrics.countComments());
    }

    @Test
    void reportsAreCountedPerStatus() {
        PostEntity post = data.post(data.user("author"), "reported");
        // a reporter can report a given post once
        data.report(data.user("reporter1"), post, ReportStatus.OPEN);
        data.report(data.user("reporter2"), post, ReportStatus.OPEN);
        data.report(data.user("reporter3"), post, ReportStatus.DISMISSED);

        assertEquals(2, metrics.countReportsByStatus("OPEN"));
        assertEquals(1, metrics.countReportsByStatus("DISMISSED"));
        assertEquals(0, metrics.countReportsByStatus("RESOLVED"));
    }

    @Test
    void aRowExactlyAtTheEndOfTheRangeBelongsToTheNextRangeNotThisOne() {
        userCreatedAt("inside", LocalDateTime.of(2026, 11, 15, 12, 0));
        userCreatedAt("at_end", LocalDateTime.of(2026, 11, 20, 0, 0));

        Map<LocalDate, Long> perDay = metrics.countPerBucket(GrowthSource.USERS, "day",
                LocalDateTime.of(2026, 11, 10, 0, 0), LocalDateTime.of(2026, 11, 20, 0, 0), "UTC", "UTC");

        assertEquals(Map.of(LocalDate.of(2026, 11, 15), 1L), perDay);
    }

    @Test
    void postsCanBeBucketedToo() {
        UserEntity author = userCreatedAt("author", now.minusDays(300));
        data.post(author, "one", LocalDateTime.of(2026, 11, 28, 10, 0));
        data.post(author, "two", LocalDateTime.of(2026, 11, 28, 11, 0));

        Map<LocalDate, Long> perDay = metrics.countPerBucket(GrowthSource.POSTS, "day",
                LocalDateTime.of(2026, 11, 1, 0, 0), LocalDateTime.of(2026, 12, 1, 0, 0), "UTC", "Asia/Jakarta");

        assertEquals(Map.of(LocalDate.of(2026, 11, 28), 2L), perDay);
    }

    @Test
    void theRangeStartsAtTheFromInstantAndEndsBeforeTheToInstant() {
        userCreatedAt("at_start", LocalDateTime.of(2026, 11, 10, 0, 0));
        userCreatedAt("inside", LocalDateTime.of(2026, 11, 15, 12, 0));
        userCreatedAt("at_end", LocalDateTime.of(2026, 11, 20, 0, 0));

        assertEquals(2, metrics.countCreatedBetween(GrowthSource.USERS, LocalDateTime.of(2026, 11, 10, 0, 0), LocalDateTime.of(2026, 11, 20, 0, 0)),
                "from is included, to is not");
        assertEquals(0, metrics.countCreatedBetween(GrowthSource.USERS, LocalDateTime.of(2027, 1, 1, 0, 0), LocalDateTime.of(2027, 2, 1, 0, 0)));
    }
}
