-- Engagement events (likes, comments, reports) travel through Kafka and are folded into post_stats, the read model
-- the ranked feeds score from. Three tables:
--   post_stats                  one row per post: the three counters of the ranking, kept by the Kafka projector
--   engagement_outbox           events written in the same transaction as the change they describe; a relay
--                               publishes them to Kafka afterwards, so a broker outage never loses an event
--   processed_engagement_event  the event ids the projector has applied, so a redelivered event counts once

CREATE TABLE post_stats (
    post_id           UUID                     PRIMARY KEY REFERENCES posts (id) ON DELETE CASCADE,
    like_count        BIGINT                   NOT NULL DEFAULT 0,
    comment_count     BIGINT                   NOT NULL DEFAULT 0,
    open_report_count BIGINT                   NOT NULL DEFAULT 0,
    updated_at        TIMESTAMP(6) WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT ck_post_stats_non_negative CHECK (like_count >= 0 AND comment_count >= 0 AND open_report_count >= 0)
);

-- The same numbers the ranking used to count on every request: likes and comments by somebody else than the author,
-- and the open reports on the post. Posts that exist when this runs start with their real counts.
INSERT INTO post_stats (post_id, like_count, comment_count, open_report_count)
SELECT p.id,
       (SELECT count(*) FROM likes l WHERE l.post_id = p.id AND l.user_id <> p.user_id),
       (SELECT count(*) FROM comments c WHERE c.post_id = p.id AND c.user_id <> p.user_id),
       (SELECT count(*) FROM reports r WHERE r.target_type = 'POST' AND r.target_id = p.id AND r.status = 'OPEN')
FROM posts p;

CREATE TABLE engagement_outbox (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id       UUID                     NOT NULL,
    type           VARCHAR(30)              NOT NULL,
    post_id        UUID                     NOT NULL,
    post_author_id UUID                     NOT NULL,
    actor_id       UUID                     NOT NULL,
    occurred_at    TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    published_at   TIMESTAMP(6) WITH TIME ZONE,
    CONSTRAINT uk_engagement_outbox_event UNIQUE (event_id)
);
-- the relay reads the oldest unpublished rows; the partial index stays tiny because published rows leave it
CREATE INDEX idx_engagement_outbox_unpublished ON engagement_outbox (id) WHERE published_at IS NULL;
-- housekeeping deletes published rows by age
CREATE INDEX idx_engagement_outbox_published_at ON engagement_outbox (published_at) WHERE published_at IS NOT NULL;

CREATE TABLE processed_engagement_event (
    event_id     UUID                     PRIMARY KEY,
    processed_at TIMESTAMP(6) WITH TIME ZONE NOT NULL DEFAULT now()
);
CREATE INDEX idx_processed_engagement_event_at ON processed_engagement_event (processed_at);
