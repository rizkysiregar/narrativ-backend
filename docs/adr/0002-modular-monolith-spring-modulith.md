# ADR 0002: A modular monolith, with boundaries verified by Spring Modulith

- Status: accepted
- Date: 2026-11-30
- Plan and progress: [`docs/modulith-migration.md`](../modulith-migration.md) (decisions D1–D24 are referenced below)

## Context

The backend is one Spring Boot application packaged **by layer**: `controller`, `service`, `repository`, `model`,
`messaging`, ... A feature is spread over all of them, and nothing stops any class from using any other. Measured on
2026-11-30 (`3e4a590`):

- `UserRepository` is injected by 23 classes across nearly every capability; `UserBlockRepository` by 10,
  `PostCrudRepository` by 9.
- `UserManagementService` has 15 dependencies: deleting or banning an account reaches directly into posts, comments,
  likes, follows, blocks, media, devices, reports and the engagement outbox.
- There are dependency cycles between capabilities that are invisible in a layered layout: report ↔ user management,
  user ↔ authentication, post ↔ feed, post ↔ engagement, audit ↔ user.

The application works and is well tested (≈1160 tests, 90% line coverage gate), but its architecture is only a
convention, and the coupling grows with every feature. It is also a portfolio project: the architecture should be
demonstrable, not only described.

## Decision

Restructure the code into a **modular monolith** and let **Spring Modulith** verify the boundaries in the test suite.

1. **One top-level package per business capability = one application module**: `identity`, `user`, `social`,
   `post`, `engagement`, `feed`, `notification`, `moderation`, `audit`, `parameter`, `chat`, `storage`, `email`,
   `metrics`, `legal`, plus an open shared kernel `common`.
2. **Types in a module's root package are its API; everything in sub-packages is internal.** Other modules use only
   the API, or an explicitly published named interface (`events`, and `entity` where D2 requires it).
3. **The dependency graph is fixed and acyclic** (plan §3.3). `user` depends only on `storage` and `audit`; `audit`,
   `storage`, `email`, `legal` are leaves; `post` is the write side and `feed` the read side of posts (D12).
4. **Cycles are broken by events and by dependency inversion, not by moving code around until the tool is quiet:**
   - account deletion and ban are announced as `UserDeleted` / `UserBanned`; database cleanup in other modules runs
     in synchronous listeners in the same transaction (atomic as today), external side effects run after commit
     from the persisted event publication registry (D4, D5);
   - `user` reaches credentials through a port it defines and `identity` implements (D16);
   - notifications are created by `notification` listening to other modules' events (D19).
5. **Read-side exceptions are explicit:** `feed`, `metrics`, the audit log list and the counts of the admin user
   detail may query tables of other modules read-only (D3, D18, D34). Writes always go through the owning module.
6. **Out of scope:** microservices, per-module schemas, changes to HTTP or message contracts, replacing the Kafka
   outbox of ADR 0001 (D7).
7. **Enforcement in steps:** informational test (Phase 0) → violation ratchet that may only go down (end of Phase 1)
   → strict `ApplicationModules.verify()` with `allowedDependencies` per module (Phase 4). Module documentation is
   generated from the code.

## Alternatives considered

- **Keep the layered layout, add ArchUnit rules by hand.** Possible, but the rules would encode the layering, not the
  capabilities, and the module model, documentation and module tests would have to be built by hand.
- **Maven multi-module build.** Gives compile-time boundaries, but a much larger change (one `pom.xml` per module,
  shared configuration, test setup) for the same goal; it can still follow later, module by module, once the
  boundaries are clean.
- **Microservices.** Network calls, distributed transactions and separate deployments for an application run by one
  person on a small cluster. A clean modular monolith keeps that option open without paying for it now.

## Consequences

- Boundary violations fail the build (from Phase 4), so the architecture cannot erode silently.
- The module structure is visible in the code and in generated diagrams; each module can be tested on its own
  (`@ApplicationModuleTest`).
- The migration touches almost every file. It is split into pure-move commits (listed in `.git-blame-ignore-revs`)
  and separate logic commits, one PR per module, on `refactor/spring-modulith`.
- More types: module APIs, ports, events. Some flows become event-driven; where a step leaves the transaction, it is
  decided and tested explicitly (D4).
- Cross-module JPA associations stay for now (D2), so modules still share entity types through named interfaces;
  replacing them with ids is a later, measured step.
