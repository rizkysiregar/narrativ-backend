// Proves the rate limiter, which the load test keeps out of the way: one user asks for the feed faster than the limit
// allows. Run it with the NORMAL limits (not apps/narrativ-dev-loadtest), against dev:
//
//   k6 run -e FEED_LIMIT=20 -e USER_PASSWORD=... loadtest/k6/ratelimit.js
//
// Expected: the first FEED_LIMIT requests of the minute answer 200, the next ones 429 with the retry hint, and the
// user can read again once the bucket has refilled.
import { check, sleep } from 'k6';
import { login, request } from './lib/api.js';
import { PASSWORD, usernameOf } from './lib/config.js';

const FEED_LIMIT = parseInt(__ENV.FEED_LIMIT || '20', 10);

export const options = {
  vus: 1,
  iterations: 1,
  thresholds: { checks: ['rate==1'] },
  setupTimeout: '60s',
};

export default function () {
  const session = login(usernameOf(1), PASSWORD);
  if (!session) throw new Error('log in failed: run seed.js first');

  let ok = 0;
  let limited = 0;
  let retryHint = true;
  let sawLimitCode = true;
  for (let i = 0; i < FEED_LIMIT * 2; i++) {
    const response = request('GET', '/posts?size=1', { token: session.token, name: 'feed' });
    if (response.status === 200) {
      ok++;
    } else if (response.status === 429) {
      limited++;
      retryHint = retryHint && Number(response.headers['X-Rate-Limit-Retry-After-Seconds']) > 0;
      try {
        sawLimitCode = sawLimitCode && response.json('errorCode') === 'RATE_LIMIT';
      } catch (e) {
        sawLimitCode = false;
      }
    }
  }
  check(null, {
    'the requests within the limit were served': () => ok >= FEED_LIMIT && ok <= FEED_LIMIT + 2,
    'the requests over the limit got 429': () => limited >= FEED_LIMIT - 2,
    '429 carries the retry hint header': () => retryHint,
    '429 carries the RATE_LIMIT error code': () => sawLimitCode,
  });

  // the bucket refills over a minute: after a pause the user is served again
  sleep(65);
  check(request('GET', '/posts?size=1', { token: session.token, name: 'feed' }), { 'served again after the pause': (r) => r.status === 200 });
}
