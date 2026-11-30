# Load tests (k6)

Capacity tests for the narrativ-service API, written with [k6](https://k6.io). They run against **dev** only.

| Script | What it does |
|---|---|
| `k6/seed.js` | Fills dev with test data: 200 users (made by an admin, no email OTP), 15 posts each, a follow graph. Run once. |
| `k6/mixed.js` | The load test: 70% home feed (1 to 5 cursor pages), 15% like + unlike, 5% comment, 5% search (posts and users), 5% new post. A fixed number of iterations per second (an open model), as a ramp in 7 steps or as a long soak. |
| `k6/ratelimit.js` | Proves the rate limiter (429, retry hint, refill), which the load test keeps out of the way. Needs the **normal** limits. |

## Why the rate limits are lifted for the load test

Dev allows a user 20 feed requests a minute and an address 10 logins a minute. At those limits a load test would measure
the rate limiter, not the service. The overlay `apps/narrativ-dev-loadtest` of the GitOps repository raises every
bucket to 1,000,000 a minute; its README says how to switch the Argo CD application to it for a run and back (do not
forget the way back). The limiter still runs, so its cost is part of the numbers. `ratelimit.js` is the test of its
behavior and runs with the normal limits.

## Where to run it from

Not through the Cloudflare Tunnel: the tunnel and the Wi-Fi would be what is measured. Use a machine on the homelab
LAN against the ingress, or a Job in the cluster against the Service:

```
BASE_URL=http://narrativ-service.narrativ-dev.svc.cluster.local/api/v1     # from inside the cluster
```

Dev and prod share the machines, so a run also takes CPU and I/O from prod. Note the time of every run to explain a dip
on the prod graphs.

## Running

```bash
# 0. lift the rate limits (apps/narrativ-dev-loadtest, see its README), then check
export BASE_URL=http://<ingress or service>/api/v1

# 1. once: the test data (admin credentials of dev)
k6 run -e ADMIN_USERNAME=... -e ADMIN_PASSWORD=... loadtest/k6/seed.js

# 2. a short run to see that everything works (setup logs the 200 users in first: a minute or more, then the load starts)
k6 run -e PROFILE=soak -e SOAK_RATE=5 -e SOAK_DURATION=1m loadtest/k6/mixed.js

# 3. find where the service gives in: 7 steps up to PEAK_RATE iterations per second, 2 minutes each
k6 run -e PROFILE=ramp -e PEAK_RATE=150 --summary-export loadtest/results/ramp.json loadtest/k6/mixed.js

# 4. hold 70% of the rate where step 3 started to hurt, for 20 to 30 minutes, to see leaks and lag
k6 run -e PROFILE=soak -e SOAK_RATE=80 -e SOAK_DURATION=30m loadtest/k6/mixed.js

# 5. put the normal limits back, then prove the limiter
k6 run -e USER_PASSWORD=... loadtest/k6/ratelimit.js
```

Settings (`-e NAME=value`): `BASE_URL`, `USERS` (200), `USER_PREFIX` (`ltuser`), `USER_PASSWORD`, `PEAK_RATE`, `SOAK_RATE`,
`SOAK_DURATION`, `MAX_VUS` (400), `POSTS_PER_USER`, `FOLLOWS_PER_USER`.

An iteration is one action of the mix (a feed read can be 1 to 5 requests), so requests per second are higher than
iterations per second: read both from the k6 summary.

## Reading the result

The thresholds in `mixed.js` are the pass line (feed p95 under 500 ms, p99 under 1 s, under 2% errors, and no dropped
iterations). `dropped_iterations` above zero means k6 ran out of VUs: raise `MAX_VUS`, or the rig is the limit, not
the service.

Watch these in Grafana during the run, with the step times of the ramp next to them:

- request rate and p95/p99 per endpoint, and the 5xx rate (Spring Boot, `http_server_requests`)
- Hikari: active, pending and timed out connections (`hikaricp_connections_*`): pending above zero is the pool
- JVM: CPU, heap and GC pauses of `narrativ-app`; the pod's CPU against its limit (a throttled pod looks like a slow app)
- PostgreSQL: connections, slow queries, CPU and disk I/O of the node
- Kafka: consumer lag of the `<group>-post-stats` group and the size of `engagement_outbox` (rows not yet relayed); the
  projector falling behind is visible here long before a request is slow
- RabbitMQ: queue depth and the DLQs
- Redis: CPU and latency (the rate limiter and the feed ranking cache live there)

Write the findings in `docs/performance/` (one file per run: date, commit, the numbers per step, the first bottleneck,
what was changed, and the numbers after). The first bottleneck and its fix is the part worth telling.

## Test data

Users are `ltuser0001` to `ltuser0200` with the password `LoadTest#2026` (override with `USER_PASSWORD`), flagged
`seeded` so the admin panel can filter them out (`GET /admin/users?seeded=true`). Running `seed.js` again is safe.
