# Modules

Generated from the code by `ModuleDocumentationTest`; do not edit. Refresh with
`./mvnw test -Dtest=ModuleDocumentationTest -Dmodulith.docs.output=docs/modules`.
The rules behind it are in [the migration plan](../modulith-migration.md) and
[ADR 0002](../adr/0002-modular-monolith-spring-modulith.md); every module may also use `common`.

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

| Module | Uses | Used by | Details |
|---|---|---|---|
| Audit (`audit`) | - | `identity`, `moderation`, `notification`, `parameter`, `user` | [canvas](module-audit.adoc) |
| Chat (`chat`) | `parameter`, `social`, `user` | - | [canvas](module-chat.adoc) |
| E-mail (`email`) | - | `identity`, `notification` | [canvas](module-email.adoc) |
| Engagement (`engagement`) | `post`, `social`, `user` | `feed`, `moderation`, `notification` | [canvas](module-engagement.adoc) |
| Feed (`feed`) | `engagement`, `parameter`, `post`, `social`, `storage`, `user` | - | [canvas](module-feed.adoc) |
| Identity (`identity`) | `audit`, `email`, `user` | - | [canvas](module-identity.adoc) |
| Legal pages (`legal`) | - | - | [canvas](module-legal.adoc) |
| Metrics (`metrics`) | `moderation` | - | [canvas](module-metrics.adoc) |
| Moderation (`moderation`) | `audit`, `engagement`, `notification`, `post`, `storage`, `user` | `metrics` | [canvas](module-moderation.adoc) |
| Notification (`notification`) | `audit`, `email`, `engagement`, `parameter`, `post`, `social`, `storage`, `user` | `moderation` | [canvas](module-notification.adoc) |
| Object storage (`storage`) | - | `feed`, `moderation`, `notification`, `post`, `user` | [canvas](module-storage.adoc) |
| Parameters (`parameter`) | `audit` | `chat`, `feed`, `notification` | [canvas](module-parameter.adoc) |
| Post (`post`) | `storage`, `user` | `engagement`, `feed`, `moderation`, `notification` | [canvas](module-post.adoc) |
| Social (`social`) | `user` | `chat`, `engagement`, `feed`, `notification` | [canvas](module-social.adoc) |
| User (`user`) | `audit`, `storage` | `chat`, `engagement`, `feed`, `identity`, `moderation`, `notification`, `post`, `social` | [canvas](module-user.adoc) |
