# ADR 0001: Engagement events through Kafka, ranking from `post_stats`

- Status: accepted
- Date: 2026-11-28

## Context

The ranked feeds (explore, and the suggestions under the home feed) score a post from three numbers: likes and
comments by somebody other than the author, and the open reports. Until now `findRankingCandidates` counted them with
three subqueries per candidate, on every ranking: up to 5000 candidates, 15000 subqueries, for every viewer's first
page. That is fine at today's size and gets worse with every post and every like. It also leaves no room for signals
that are more expensive than a count.

The existing event path (RabbitMQ) does not fit this data:

- A like published after the commit is **fire and forget**. If the process dies, or the broker is down, between the
  commit and the publish, the event is gone for good (`PostEventPublisher` only logs the failure).
- A queue **forgets** a message once it was consumed. A new consumer (trending, analytics) can never see the past, and
  a counter that turns out wrong cannot be rebuilt from anything but the source tables.
- Only one consumer sees a message. Several independent readers of the same facts need a copy per reader.

RabbitMQ stays for what it is good at: tasks that run once (push, email, video thumbnail).

## Decision

Likes, unlikes, comments, deleted comments and reports on posts are **facts**, written to a Kafka topic
(`narrativ.<env>.engagement.events`, key = `postId`) and folded into a read model, `post_stats`, which the ranking
reads.

1. **Transactional outbox, polling relay.** The event is inserted into `engagement_outbox` in the same transaction as
   the change. A relay polls the table and publishes. This removes the dual write: there is no moment where the change
   is committed and the event is only in memory. Debezium (change data capture) would do the same without polling and
   is the natural next step; the polling relay needs no extra infrastructure and is plenty at this volume.
2. **Key = `postId`.** Kafka orders only within a partition. All events of a post share one, so a like followed by its
   unlike is read in that order. A key of `userId` would spread one post over every partition and lose that.
3. **At-least-once everywhere, exactly-once effect.** The relay can publish a row twice (crash between the
   acknowledgement and the stamp) and the broker can redeliver. The projector writes the event id and the counter
   change in **one database transaction**, so a repeat is recognised and skipped. The ids are kept 14 days (the topic
   keeps 7).
   Considered and rejected: deduplicating in Redis (as the RabbitMQ consumers do). Redis and Postgres cannot commit
   together, so a crash between the two either loses or doubles a count.
4. **Counters move by deltas in one SQL statement** (`INSERT ... ON CONFLICT DO UPDATE`), clamped at 0, so two
   consumers never race on a read-modify-write.
5. **Failures.** The listener retries 3 times (1s, 2s, 4s) and then publishes the event to `<topic>.dlt` with the
   exception in its headers; events that cannot succeed on a retry (unreadable, incomplete) skip the retries. The
   consumer must not stop on one bad event. An unreadable message is parked as the original bytes.
6. **Partitions 3, replication factor 3, `min.insync.replicas=2`, `acks=all`, idempotent producer.** Three partitions
   allow up to three consumers per group; the cluster has three brokers and survives the loss of one without losing or
   refusing a write.
7. **Rollout.** The migration backfills `post_stats` from the source tables, with the same definition the ranking
   used. `PostStatsReconcileJob` recomputes recent posts on demand and reports the drift.

## Consequences

- The ranking no longer counts; it joins one indexed row per post. A post without a row has no engagement.
- `post_stats` is **eventually consistent**: a like shows in the ranking when the relay and the projector have run, a
  second or so under normal load. A snapshot of a ranking is cached for 30 minutes anyway.
- If Kafka is down, requests still succeed, events wait in the outbox, and the counters are stale until it is back.
  Nothing is lost.
- Changes that bypass the services (a manual SQL fix) are not seen. Likes removed with an account deletion are covered
  (one unlike per like), a hard-deleted post takes its `post_stats` row with it (`ON DELETE CASCADE`). Anything else
  is what the reconcile job is for.
- The relay publishes in id order, but an id is assigned at insert and not at commit, so two transactions that overlap
  can become visible in the opposite order. That does not matter here: the counters are sums, and the only pair of
  events that must stay in order (one user's like and unlike of a post) comes from two separate requests.
- Two more tables to keep small: published outbox rows are deleted after 3 days, processed ids after 14.
- The dev and prod environments share one cluster, so group ids and topic names must differ per environment.
- **Rebuilding** `post_stats` from the log (truncate it and `processed_engagement_event`, reset the group's offsets to
  earliest) works for as long as the topic retention (7 days) covers the history that matters; older history comes from
  the backfill query in V22.

## Not done, on purpose

- Impressions and creator insights (a much higher volume, where Kafka is the right tool and Kafka Streams the next
  step) are a separate piece of work.
- Debezium instead of the polling relay.
- Schema registry. The event is a small JSON document with a fixed default type on the consumer; a second producer or
  consumer is the moment to add Avro or JSON Schema.
