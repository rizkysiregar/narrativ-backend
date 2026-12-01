# NARRATIV Backend

Backend REST API for **NARRATIV**, a social storytelling app: users publish posts (text with up to 5 images/videos),
follow each other, like and comment, and receive push notifications. The same service also powers the web admin panel
(moderation, reports, metrics, broadcasts).

- Mobile clients authenticate with email/password or Google, protected by a JWT and (optionally) Firebase App Check.
- Media goes straight from the client to MinIO through presigned URLs; video thumbnails are made by a separate
  service, `narrativ-media-worker`, over RabbitMQ.
- Side effects such as pushes, emails and thumbnails run asynchronously over RabbitMQ, so a slow broker never fails
  an HTTP request.

> The source is public for review only. It is not open source: see [LICENSE](LICENSE).

**Related repositories:** [narrativ-android](https://github.com/rizkysiregar/narrativ-android) (the native Android
client) and [narrativ-media-worker](https://github.com/rizkysiregar/narrativ-media-worker) (video thumbnails).

---

## Tech stack

| Area           | Technology                                                               |
|----------------|--------------------------------------------------------------------------|
| Language       | Java 25                                                                  |
| Framework      | Spring Boot 4.0 (Web MVC, Data JPA, Security, Validation, Thymeleaf)     |
| Database       | PostgreSQL, schema managed by Flyway (`ddl-auto: validate`)              |
| Cache / limits | Redis (OTPs, refresh tokens, event deduplication, Bucket4j rate limits)  |
| Messaging      | RabbitMQ (tasks: push, email, thumbnails), Kafka (engagement event log)  |
| Object storage | MinIO (S3 compatible), presigned upload and download URLs                |
| Push / auth    | Firebase Admin SDK (FCM, App Check), Google ID token verification        |
| Email          | Spring Mail (SMTP) with Thymeleaf HTML templates                         |
| API docs       | springdoc-openapi (Swagger UI)                                           |
| Observability  | Actuator, Micrometer Prometheus, Zipkin tracing, JSON logs (Logstash)    |
| Build / CI     | Maven wrapper, JaCoCo, OWASP Dependency-Check, Docker, Jenkins, Argo CD  |

## Features

### Mobile app (role `USER`)

- **Authentication**: register with an email OTP, log in with email/password or Google, refresh tokens, log out,
  forgot/reset password via OTP.
- **Account**: view and edit your profile (name, phone and a bio of up to 160 characters, shown on your public
  profile; an empty bio removes it), upload/replace/remove a profile image, delete your account (password
  confirmation).
- **Posts and feed**: create a post with up to 5 media (presigned upload URL per media), delete your own post, global
  home feed, following feed, a user's posts, open one post by id (the old explore feed stays for installed Android builds).
- **Social**: follow/unfollow, followers/following lists, follow status, like/unlike with like counts, comments and
  threaded replies. The author of a post can pin one comment on top, and a comment can quote part of the caption.
- **Safety**: block/unblock users (blocked users disappear from feeds, comments and notifications), report posts,
  comments or users.
- **Search**: search users (by username or name) and posts (by the words of the caption), and view public profiles.
- **Devices and notifications**: register/deactivate an FCM device token. You get a push when someone you follow
  posts, when someone likes or comments on your post, replies to your comment, follows you or pins your comment
  (email for replies if you have no active device).
- **Notification inbox**: the same events land in an in-app inbox, grouped ("ani and 3 others liked your post"), with
  an unread count and mark read / mark all read. Redelivered events never create a duplicate entry, and entries
  older than 90 days are cleaned up.
- **Legal pages**: public HTML privacy policy, terms and account deletion pages (EN/ID).

### Admin panel (role `ADMIN`)

- Dashboard metrics: overview and user/post growth by range.
- User management: search, detail, edit, ban/unban, force logout; list admins and register new admins.
- Content moderation: take down/restore posts and comments, hard-delete posts. The author is notified.
- Reports: list, detail, resolve (with an action) or dismiss.
- Notifications: broadcast pushes to everybody, Android only or web only (queued, sent in the background, with sent/failed counts in the history), manage notification templates.
- App parameters (key/value configuration) CRUD.
- Audit log of every admin action.

### Cross-cutting

- **Uniform response envelope** (`BaseResponse`: `code`, `message`, `data`, plus `errorCode`/`args` on errors),
  applied by `CustomResponseAdvise`; errors are mapped centrally in `RestErrorHandlerControllerAdviser`. The
  OpenAPI document shows the same envelope (`ResponseEnvelopeCustomizer`) plus an `ErrorResponse` schema, so clients
  can generate their types from `/v3/api-docs`.
- **Web client session**: a request with `X-Client-Platform: web` gets its refresh token as an HttpOnly,
  `SameSite=Strict` cookie scoped to `/api/v1/auth` instead of the `refreshToken` field (login, Google login,
  refresh, email change); `/auth/refresh` and `/auth/logout` then take no body. Mobile clients are unchanged
  (`WebSessionCookie`).
- **i18n**: messages in English and Indonesian, chosen from the `Accept-Language` header (`LocaleFilter`).
- **Rate limiting** per user (or per client IP for anonymous `/auth/**`), with separate buckets for feed, post
  creation, uploads, interactions and auth.
- **Firebase App Check** on mobile endpoints, in `off` / `log` / `enforce` mode.
- **Request tracing**: every request gets a trace id and a single access log line with a redacted body and the
  caller's `X-Client-Platform`/`X-App-Version` (`client=web/1.0.0`).
- **Scheduled jobs**: a casual-push broadcast every 8 hours (`FirebaseSchedulerService`, **off by default**: the
  `feature.casual-push.enabled` app parameter turns it on; promotions are sent by hand from the admin broadcast page), inbox retention
  (`NotificationRetentionJob`, 90 days by default) and an orphan media cleanup (`OrphanMediaCleanupService`, off by
  default, supports dry-run).

## Architecture

```mermaid
flowchart LR
    subgraph Clients
        Android["Android app"]
        Web["Web client / admin panel"]
    end

    Edge["Cloudflare Tunnel<br/>+ ingress-nginx"]

    subgraph Service["narrativ-service (Spring Boot)"]
        direction TB
        Filters["Filters<br/>RequestTrace → AppCheck → JWT → RateLimit"]
        Controllers["Controllers<br/>(REST, response envelope)"]
        Services["Services<br/>(business logic)"]
        Repos["Spring Data JPA<br/>repositories"]
        Publishers["Event publishers<br/>(after commit)"]
        Consumers["Consumers<br/>(idempotent)"]
        Filters --> Controllers --> Services
        Services --> Repos
        Services --> Publishers
    end

    Postgres[("PostgreSQL<br/>Flyway")]
    Redis[("Redis<br/>OTP, refresh tokens,<br/>rate limits, dedup")]
    MinIO[("MinIO<br/>media")]
    Rabbit{{"RabbitMQ<br/>post.exchange + DLQs"}}
    Kafka{{"Kafka<br/>engagement events + dlt"}}
    Worker["narrativ-media-worker"]
    FCM["Firebase<br/>FCM, App Check"]
    SMTP["SMTP"]

    Android & Web --> Edge --> Filters
    Android & Web -. "presigned upload" .-> MinIO
    Repos --> Postgres
    Services --> Redis
    Services -. "presign URLs" .-> MinIO
    Publishers --> Rabbit --> Consumers
    Services -. "outbox, same transaction" .-> Postgres
    Postgres -. "relay" .-> Kafka --> Consumers
    Rabbit <--> Worker
    Worker --> MinIO
    Consumers --> Postgres
    Consumers --> FCM
    Consumers --> SMTP
```

- **Synchronous path:** every request passes the servlet filters (trace id and access log, App Check, JWT, rate
  limit), then `controller` → `service` → `repository`. Responses are wrapped in one envelope (`BaseResponse`) and
  errors are mapped in one place.
- **Asynchronous path:** side effects (pushes, emails, inbox entries, thumbnails) are published to RabbitMQ only
  after the database transaction commits, so a rolled-back request never notifies anyone and a slow broker never
  fails a request. Consumers deduplicate redeliveries through Redis, and every queue has a dead-letter queue.
- **Engagement events go through Kafka:** a like, an unlike, a comment, a deleted comment or a report on a post is
  written to an outbox table in the same transaction as the change, a relay publishes it to Kafka, and a consumer
  folds it into `post_stats`, the counters the ranked feeds score from (see [Engagement events](#engagement-events-kafka)
  and [ADR 0001](docs/adr/0001-engagement-events-kafka.md)).
- **Media never passes through the service:** clients upload straight to MinIO with presigned URLs, and the
  service only stores object keys.

## API overview

All paths are under the context path `/api/v1` (port `9091` by default). Swagger UI is served at the root path in
`dev` / `local-dev` and disabled in `prod`.

| Group         | Endpoints                                                                                              |
|---------------|--------------------------------------------------------------------------------------------------------|
| Auth          | `POST /auth/register`, `/auth/register/otp`, `/auth/register/verify-otp`, `/auth/login`, `/auth/google`, `/auth/refresh`, `/auth/logout`, `/auth/forgot-password`, `/auth/verify-otp`, `/auth/reset-password`, `/auth/admin/login`, `/auth/register-admin` |
| Me            | `GET/PATCH /users/me`, `POST /users/me/profile-image/upload-url`, `PUT/DELETE /users/me/profile-image`, `POST /users/me/email/otp`, `POST /users/me/email`, `POST /users/me/deletion`, `GET /users/me/blocks` |
| Inbox         | `GET /users/me/notifications`, `GET /users/me/notifications/unread-count`, `POST /users/me/notifications/read`, `POST /users/me/notifications/read-all` |
| Users         | `GET /users` (legacy), `GET /users/search`, `GET /users/by-username/{username}`, `GET /users/{userId}`, `POST/DELETE /users/{userId}/follow`, `GET /users/{userId}/followers`, `/following`, `/follow-status`, `POST/DELETE /users/{userId}/block` |
| Posts         | `GET /posts`, `/posts/search`, `/posts/explore` (legacy), `/posts/following`, `/posts/{postId}`, `/posts/users/{username}/posts`, `POST /posts/upload-url`, `POST /posts`, `DELETE /posts/{postId}` |
| Interactions  | `POST /posts/{postId}/like`, `DELETE /posts/{postId}/dislike`, `GET /posts/{postId}/likes/count`, `GET/POST /posts/{postId}/comments`, `PUT/DELETE /posts/{postId}/pinned-comment`, `DELETE /comments/{commentId}`, `GET /comments/{commentId}/replies` |
| Others        | `POST /reports`, `POST /devices`, `POST /devices/deactivate`, `GET /devices/web-push-config`, `GET /files/presign-url`, `GET /legal/{privacy-policy,terms,delete-account}` |
| Admin         | `/admin/users`, `/admin/admins`, `/admin/posts`, `/admin/comments`, `/admin/reports`, `/admin/metrics`, `/admin/notifications`, `/admin/notification-templates`, `/admin/parameters`, `/admin/audit-logs` |
| Actuator      | `/actuator/health`, `/info`, `/metrics`, `/prometheus` (separate port when `MANAGEMENT_SERVER_PORT` is set) |

The feeds (`GET /posts`, `/posts/following`, `/posts/explore`, `/posts/users/{username}/posts`) page with `page` or,
preferably, with `cursor`: every page answers `nextCursor` (absent on the last page), and passing it back returns the
posts after it without duplicates when new posts arrive while scrolling. Each post carries the author's
`profileImageUrl`.

- **Home** (`GET /posts`, `/posts/following`) shows your own posts and those of the people you follow, newest first,
  with three suggestions (ranked posts of people you do not follow, marked `"suggested": true`) after every ten
  posts, so a new account does not start on an empty screen. Home is the only content page of the web and Android
  apps; search lives inside it.
- **Search** (`GET /posts/search`, `GET /users/search`) is Postgres only, no extra service: full-text search
  (`to_tsvector('simple', caption)` with a GIN index) for posts and `pg_trgm` for usernames and names. Blocks, takedowns
  and bans are filtered in the same SQL query, so a result is never one the viewer may not see. If the database role
  may not create the `pg_trgm` extension, the migration warns instead of failing.
- **Explore** (`/posts/explore`, legacy: kept alive for installed Android builds, not shown by the current apps) shows every post you may see except taken down ones, so it is only empty when there
  is nothing to show. The posts of the last 7 days come first, ranked by
  `(likes + 2 x comments + 1) / (age in hours + 2)^1.5 / (1 + open reports)`, with posts of people you follow
  multiplied by 0.5 and your own by 0.2 (new faces first), and at most 2 posts of one author in every 10. Older posts
  follow by date. The ranking of a scroll is kept in Redis for 30 minutes, so the order does not
  shift between its pages; without Redis explore is by date only.
- The weights are app parameters under `feed.ranking.*` (seeded by V15 and V16) and can be tuned from App management without
  a deploy.

The email of an account changes in two steps: `POST /users/me/email/otp` mails an OTP to the new address, then
`POST /users/me/email` with that OTP and the current password (or a Google id token) changes it, ends the other
sessions and answers a new token pair.

Authenticated endpoints expect `Authorization: Bearer <access token>`; mobile endpoints may also need the
`X-Firebase-AppCheck` header depending on the App Check mode.

## Asynchronous messaging

All events go through the `post.exchange` topic exchange. Every queue has a matching DLQ on `dlx.exchange`, and
consumers deduplicate redeliveries through Redis (`EventDeduplicator`).

| Routing key                 | Queue                            | Consumer                       | Effect                                            |
|-----------------------------|----------------------------------|--------------------------------|---------------------------------------------------|
| `post.created`              | `notification.queue`             | `NotificationConsumer`         | Push to the author's followers (skips blocks)     |
| `email.requested`           | `email.send.queue`               | `EmailConsumer`                | Sends an OTP or a templated email (retry, then `email.send.dlq`); an OTP message expires with the code |
| `post.liked`                | `post.liked.queue`               | `PostLikeConsumer`             | Inbox entry + "X liked your post" push, at most once per liker |
| `comment.replied`           | `comment.reply.queue`            | `CommentReplyConsumer`         | Inbox entry + push/email to the replied-to user and post owner |
| `activity.created`          | `activity.queue`                 | `ActivityConsumer`             | Inbox entry + push for a new follower or a pinned comment |
| `broadcast.requested`       | `broadcast.queue`                | `BroadcastConsumer`            | Pushes an admin broadcast to the devices of its audience, records the counts |
| `video.thumbnail.requested` | `video.thumbnail.request.queue`  | `narrativ-media-worker` (ext.) | Generates a thumbnail for an uploaded video       |
| `video.thumbnail.generated` | `video.thumbnail.result.queue`   | `VideoThumbnailResultConsumer` | Stores the thumbnail key on the post media        |

### Admin broadcasts

Nobody ever subscribed to the FCM topic `global`, so a broadcast to it reached no one while Firebase still answered
OK. A broadcast now goes to the push tokens in `user_device` instead: `POST /admin/notifications/broadcast` with an
`audience` (`ALL`, `ANDROID` or `WEB`) saves a `QUEUED` row (with its audit entry) and publishes `broadcast.requested`;
`BroadcastConsumer` claims the row (`QUEUED` to `SENDING` in one statement, so a redelivery never pushes twice), and
`BroadcastDispatcher` walks the active devices of active users a page at a time (keyset on the device id) and pushes
through FCM with bounded concurrency. Dead tokens are retired and counted, and the row ends as `SENT`, `PARTIAL` or
`FAILED` with `sentCount`, `invalidatedCount` and `failedCount`. The old body with `topic: "global"` still works
(it means `ALL`); any other topic is still sent straight to FCM.

### Engagement events (Kafka)

Likes, comments and reports are facts that several readers care about and that must survive a broker outage, so they
do not go through RabbitMQ (which is for one-off tasks) but through a Kafka topic that keeps them.

```
service (one DB transaction) ──► engagement_outbox ──► relay ──► Kafka topic ──► post-stats-projector ──► post_stats
                                                      (polls)   key = postId     (consumer group)         (ranking reads it)
                                                                      └─ failures: 3 retries, then <topic>.dlt
```

- **Outbox:** `EngagementOutbox.record(...)` inserts the event in the transaction of the like, comment or report, so
  the change and its event commit together. A broker that is down never fails a request and never loses an event.
- **Relay** (`EngagementOutboxRelay`): polls the table, sends in id order with `acks=all` and an idempotent
  producer, stamps rows only after the broker acknowledged them, and stops at the first failure so the order of a
  post's events never swaps. One instance relays at a time (a Postgres advisory lock).
- **Key = `postId`:** all events of a post land on one partition, so a like and its unlike are read in order.
- **Projector** (`EngagementEventConsumer` → `PostStatsProjector`): one transaction per event records the event id in
  `processed_engagement_event` and moves the counters, so an event delivered twice counts once. The author's own likes
  and comments are ignored, as the ranking always did.
- **Failures:** a failing event is retried 3 times (1s, 2s, 4s), then parked on `<topic>.dlt` with the exception in
  its headers. An event that can never succeed (unreadable or incomplete) skips the retries. Either way the events
  behind it go on.
- **Safety net:** `PostStatsReconcileJob` (`app.engagement.reconcile.enabled=true`, off by default) recomputes the
  counters of recent posts from the likes, comments and reports and logs how many posts were wrong.
- **Replay:** to rebuild `post_stats` from the log, truncate `post_stats` and `processed_engagement_event`, then reset
  the offsets of the `<group>-post-stats` group to earliest.

The brokers are the shared 3-node cluster (replication factor 3, `min.insync.replicas=2`); locally it is one broker
from `docker-compose.yml` (UI at http://localhost:8081). Dev and prod share the cluster, so `KAFKA_CONSUMER_GROUP_ID`
and `KAFKA_TOPIC_ENGAGEMENT_EVENTS` differ per environment.

| Topic (per environment)             | Key      | Value             | Consumer group            | Effect                                   |
|-------------------------------------|----------|-------------------|---------------------------|------------------------------------------|
| `narrativ.<env>.engagement.events`  | `postId` | `EngagementEvent` | `<group>-post-stats`      | Keeps `post_stats` (likes, comments, open reports) |
| `narrativ.<env>.engagement.events.dlt` | `postId` | the failed event | none (look at it by hand) | Parking place for events that failed     |

## Project structure

The backend is a **modular monolith**: one package per business capability (a *module*), verified by
[Spring Modulith](https://spring.io/projects/spring-modulith). One deployable, one database, but the boundaries
between capabilities are enforced by the build: a module may only use the modules it declares, only through their
published API, and without cycles. The rules and the history of how the code got there are in
[ADR 0002](docs/adr/0002-modular-monolith-spring-modulith.md) and [docs/modulith-migration.md](docs/modulith-migration.md);
a generated page per module is in [docs/modules](docs/modules/README.md).

```
src/main/java/com/rizkysiregar/narrativ/
├── NarrativApplication.java
├── common/         # shared kernel (an open module): response envelope, errors, i18n, security filters, configuration
├── identity/       # sign-in (password, Google), JWT, refresh tokens, OTP, e-mail change
├── user/           # the account and profile, admin user management, lifecycle events (UserDeleted, UserBanned, ...)
├── social/         # follows, blocks, other users' profiles and the user search
├── post/           # the write side of posts: create, delete, media, upload URLs, video thumbnails
├── feed/           # the read side of posts: post detail, home, explore, following, search, ranking
├── engagement/     # likes, comments, the Kafka outbox and the projector behind post statistics
├── notification/   # inbox, push, devices, broadcasts, templates; turns events of other modules into notifications
├── moderation/     # reports, takedown and restore, the admin lists of posts and comments
├── chat/           # the Marpokat chat integration
├── audit/          # the admin audit log
├── parameter/      # app parameters and feature flags
├── metrics/        # the admin dashboard numbers
├── storage/        # object storage (MinIO)
├── email/          # sending e-mail
└── legal/          # privacy policy, terms, delete-account pages
```

Inside a module, the root package is its **API** (what other modules may call), and the sub-packages say what is what:

| Package | Contents |
|---|---|
| `<module>` (root) | the API: query and command interfaces, the DTOs and enums that appear in their signatures |
| `<module>.web` | REST controllers and their request/response types; nobody depends on a controller |
| `<module>.internal` | everything else: services, repositories, consumers, jobs, implementations of the API |
| `<module>.entity` | JPA entities that other modules may reference (published as the `entity` named interface) |
| `<module>.events` | the events the module publishes (published as the `events` named interface) |

Modules talk to each other in three ways, never through another module's repositories: **queries** and **commands**
(`PostQueries`, `PostCommands`, `UserQueries`, ...) for what a request needs now, **events** for what other modules
should react to (`UserDeleted`, `UserFollowed`, ...), and a small **port** where the dependency would point the wrong way
(`CredentialsPort`: defined in `user`, implemented by `identity`). Events whose listeners may lag are kept in the
Spring Modulith event publication registry (table `event_publication`) until they are delivered.

Every module may also use `common`. The graph below is generated from the code (`ModuleDocumentationTest`), and
`ModularityTests` fails the build on any dependency it does not show.


```mermaid
flowchart TD
    chat --> parameter
    chat --> social
    chat --> user
    engagement --> post
    engagement --> social
    engagement --> user
    feed --> engagement
    feed --> parameter
    feed --> post
    feed --> social
    feed --> storage
    feed --> user
    identity --> audit
    identity --> email
    identity --> user
    legal
    metrics --> moderation
    moderation --> audit
    moderation --> engagement
    moderation --> notification
    moderation --> post
    moderation --> storage
    moderation --> user
    notification --> audit
    notification --> email
    notification --> engagement
    notification --> parameter
    notification --> post
    notification --> social
    notification --> storage
    notification --> user
    parameter --> audit
    post --> storage
    post --> user
    social --> user
    user --> audit
    user --> storage
```

```
narrativ-backend/
├── src/main/resources/
│   ├── application.yml              # shared config, every value read from env vars
│   ├── application-{local-dev,dev,prod}.yml
│   ├── db/migration/                # Flyway migrations V1..V24
│   ├── i18n/messages*.properties    # EN (default) and ID messages
│   ├── legal/                       # privacy policy, terms, delete-account pages (EN/ID)
│   ├── templates/email/             # OTP, comment reply and email change emails
│   └── logback-spring.xml
├── src/test/java/...                # tests live in the package of the module they test (JUnit 5, Mockito, AssertJ)
├── deploy/                          # *.secrets.env.example for dev/prod Kubernetes secrets
├── docs/                            # deployment and CI guides, ADRs, the migration plan, generated module docs
├── Dockerfile                       # layered JRE image, non-root user 10001
└── Jenkinsfile                      # CI + GitOps pipeline
```

Request flow: a controller (`<module>.web`) calls the services of its module; side effects for other modules are
published as events (in the transaction for what must commit together, after the commit through RabbitMQ for pushes,
e-mail and thumbnails, through the Kafka outbox for engagement facts).

## Getting started

### Prerequisites

- JDK 25
- Maven 3.9+ (or the bundled `./mvnw`)
- Access to PostgreSQL, Redis, RabbitMQ and MinIO (the shared development infrastructure, or your own)
- A Firebase service account key for push notifications (optional locally)

### 1. Clone

```shell
git clone https://github.com/rizkysiregar/narrativ-backend.git
cd narrativ-backend
```

### 1b. Run fully local (recommended for day-to-day work)

`docker-compose.yml` runs PostgreSQL, Redis, RabbitMQ, Kafka, MinIO and Mailpit on your machine, apart from the shared dev
environment (own database, vhost, topics and bucket; emails land in Mailpit instead of real mailboxes).

```shell
docker compose up -d
cp .env.local.example .env.local     # set FIREBASE_CREDENTIALS_FILE and SECRET_KEY (openssl rand -base64 64)
./mvnw spring-boot:run               # profile "local"
```

`.env.local` is read after `.env` and wins over it; remove it to run against the dev infrastructure again (step 2).
`docker compose down -v` wipes all local data. UIs: RabbitMQ http://localhost:15672, Kafka http://localhost:8081,
MinIO http://localhost:9001, Mailpit http://localhost:8025 (credentials in `docker-compose.yml`).

### 2. Configure the environment

```shell
cp .env.example .env
```

Fill in the empty values (database, Redis, RabbitMQ, mail, MinIO, `SECRET_KEY`, `GOOGLE_CLIENT_ID`, ...).
`application.yml` imports `./.env` automatically, so no extra export is needed. `.env` is git-ignored; never commit it.

Important variables:

| Variable                                       | Purpose                                                          |
|------------------------------------------------|------------------------------------------------------------------|
| `SPRING_PROFILES_ACTIVE`                       | `local-dev` (laptop to dev infra), `dev` or `prod` (Kubernetes)  |
| `DEV_INFRA_HOST`                               | Host of the dev PostgreSQL / Redis / RabbitMQ in `local-dev`     |
| `KAFKA_BOOTSTRAP_SERVERS`, `KAFKA_CONSUMER_GROUP_ID`, `KAFKA_TOPIC_ENGAGEMENT_EVENTS` | Kafka brokers, consumer group prefix and topic name; the last two differ per environment |
| `KAFKA_TOPIC_REPLICAS`                         | Replicas per topic, 3 by default; 1 for a single local broker    |
| `SECRET_KEY`                                   | JWT signing key                                                  |
| `FIREBASE_CREDENTIALS_FILE` / `_JSON`          | Firebase service account (file wins when both are set)           |
| `APP_APPCHECK_MODE`, `APP_APPCHECK_PROJECT_NUMBER` | App Check mode (`off` locally) and Firebase project number   |
| `APP_RATE_LIMIT_*`                             | Requests per minute for each bucket                              |
| `APP_STORAGE_ORPHAN_CLEANUP_ENABLED` / `_DRY_RUN` | Orphan media cleanup switch and dry-run                       |
| `APP_CORS_ALLOWED_ORIGINS`                     | Comma separated origins for deployed environments                |
| `LEGAL_CONTACT_EMAIL`                          | Contact on the legal pages; `prod` refuses to start without it   |
| `APP_LOGGING_REQUEST_BODY`                     | `ALWAYS` / `ERRORS` (default) / `NEVER` for request bodies in the access log|

### 3. Run

```shell
./mvnw spring-boot:run
```

The API is then available at `http://localhost:9091/api/v1`, with Swagger UI at the same address.

### Database migrations

Flyway runs on startup from `src/main/resources/db/migration`. Add a new file `V<next>__<description>.sql`; never
edit a migration that has already been applied. Hibernate only validates the schema.

## Development workflow

Run the tests before pushing:

```shell
./mvnw test
```

For a full check before merging into `master`, `verify` also writes the JaCoCo coverage report
(`target/site/jacoco/index.html`) and runs the OWASP dependency vulnerability check:

```shell
./mvnw clean verify
```

Work on a `feature/*` branch and merge through a pull request. Commits follow Conventional Commits
(`feat(post): ...`, `fix(auth): ...`).

Commits that only move code are listed in `.git-blame-ignore-revs`. GitHub skips them in blame views; to do the same
locally, run once:

```shell
git config blame.ignoreRevsFile .git-blame-ignore-revs
```

## Deployment

Deployment is fully automated; nobody builds or pushes images by hand. A merge to `master` is the release.

```text
merge to master
  → GitHub webhook → Jenkins (Jenkinsfile)
      test → package → build & push ghcr.io/rizkysiregar/narrativ-service:<sha>
      → commit the new tag to homelabs-gitops
  → Argo CD sees the GitOps commit and rolls it out to the RKE2 cluster
```

### CI/CD (Jenkins + GitOps)

The `Jenkinsfile` pipeline, triggered by the GitHub webhook on every push to `master`:

1. **Checkout** and tag the build with the 12-character commit SHA.
2. **Test**: `mvn clean test` in a `maven:3.9-eclipse-temurin-25` container. A failing test stops the release.
3. **Package** the JAR.
4. **Build and Push Image** `ghcr.io/rizkysiregar/narrativ-service:<sha>` (linux/amd64).
5. **Update GitOps Image Tag**: sets `newTag` in `apps/narrativ-dev/kustomization.yaml` of the GitOps repository and
   pushes a `deploy(narrativ-dev): <sha>` commit.

Argo CD then reconciles the new desired state. Jenkins has no Kubernetes credentials and never runs `kubectl`.
Rolling back means changing `newTag` back to an earlier SHA in the GitOps repository.

### GitOps repository

Kubernetes manifests live in a separate, private GitOps repository (`homelabs-gitops`), not in this repository:

| Path                 | Content                                                                            |
|----------------------|------------------------------------------------------------------------------------|
| `apps/narrativ-dev`  | Dev: backend + media worker, ConfigMap, Service, Ingress (tag updated by Jenkins)  |
| `apps/narrativ`      | Prod: same resources, tags promoted manually                                       |
| `apps/monitoring`    | Grafana Alloy DaemonSet: pod logs to Loki, metrics to VictoriaMetrics              |

Credentials are not in Git: they are Kubernetes Secrets created by the cluster operator (see
[`docs/deployment-secrets.md`](docs/deployment-secrets.md)).

### Docker image

The image is built by Jenkins from the `Dockerfile`, which copies the JAR from the Package stage: it runs on
`eclipse-temurin:25-jre-alpine` as non-root user `10001`, exposes `9091` and reads its config from `/app/config/`.

### Further documentation

| Document                                                                 | Topic                                          |
|--------------------------------------------------------------------------|------------------------------------------------|
| [`docs/jenkins-pipeline-setup.md`](docs/jenkins-pipeline-setup.md)       | Jenkins agent and credentials setup            |
| [`docs/rke2-gitops-deployment-guide.md`](docs/rke2-gitops-deployment-guide.md) | One-time RKE2 + Argo CD + Cloudflare setup |
| [`docs/deployment-secrets.md`](docs/deployment-secrets.md)               | How secrets and config reach the pods          |

## Security notes

- **No secrets in the repository.** Every credential (database, Redis, RabbitMQ, mail, MinIO, JWT key, Firebase
  service account) is read from environment variables. Locally they come from a git-ignored `.env`, and in Kubernetes
  from Secrets created by the cluster operator. `.env.example` and `deploy/*.secrets.env.example` only list the
  names.
- **Authentication:** JWT access tokens valid for 15 minutes, with single-use (rotated) refresh tokens stored hashed
  in Redis. Admin endpoints and the actuator need the `ADMIN` role. Passwords are hashed with BCrypt (cost 12).
- **Abuse protection:** Firebase App Check on mobile endpoints (`off` / `log` / `enforce`), per-user rate limits, a
  per-IP limit on anonymous `/auth/**` calls (login, register, OTP), and a strict 15-minute bucket for
  password-confirmed actions such as account deletion and email change.
- **Privacy in logs:** request bodies are logged with `password`, `token` and similar fields redacted, only for
  failed requests by default, and sensitive DTO fields are excluded from `toString()`.
- **Production hardening:** Swagger UI and the OpenAPI document are disabled, email verification is enforced, the
  service refuses to start without a legal contact address, and the container runs as a non-root user.
- **Dependencies:** `./mvnw verify` runs the OWASP Dependency-Check.

## License

Copyright (c) 2024-2026 Habib Rizky Almajid Siregar. All rights reserved. The code is public for review only; see
[LICENSE](LICENSE).
