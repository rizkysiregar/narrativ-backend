// The load test: a realistic mix of what the apps do, at a fixed number of iterations per second (an open model: the
// load does not slow down when the server does, which is what a crowd of real users does too).
//
//   k6 run -e PROFILE=ramp -e PEAK_RATE=120 loadtest/k6/mixed.js      find where it gives in
//   k6 run -e PROFILE=soak -e SOAK_RATE=80  loadtest/k6/mixed.js      hold a rate for a long time
//
// Run it from a machine on the LAN (or a Job in the cluster), not through the Cloudflare Tunnel, and with the rate
// limits lifted (apps/narrativ-dev-loadtest in the GitOps repository).
import { check, fail } from 'k6';
import { dataOf, request } from './lib/api.js';
import { loginAll, sessionFor } from './lib/session.js';

const PROFILE = __ENV.PROFILE || 'ramp';
const PEAK_RATE = parseInt(__ENV.PEAK_RATE || '100', 10); // iterations per second at the top of the ramp
const SOAK_RATE = parseInt(__ENV.SOAK_RATE || '60', 10);
const SOAK_DURATION = __ENV.SOAK_DURATION || '20m';
const MAX_VUS = parseInt(__ENV.MAX_VUS || '400', 10);

const SCENARIOS = {
  ramp: {
    executor: 'ramping-arrival-rate',
    startRate: 5,
    timeUnit: '1s',
    preAllocatedVUs: 50,
    maxVUs: MAX_VUS,
    // two minutes per step, so the metrics of each step can be read apart
    stages: [0.1, 0.2, 0.35, 0.5, 0.7, 0.85, 1.0].flatMap((share) => [
      { target: Math.max(5, Math.round(PEAK_RATE * share)), duration: '30s' },
      { target: Math.max(5, Math.round(PEAK_RATE * share)), duration: '90s' },
    ]),
  },
  soak: {
    executor: 'constant-arrival-rate',
    rate: SOAK_RATE,
    timeUnit: '1s',
    duration: SOAK_DURATION,
    preAllocatedVUs: 50,
    maxVUs: MAX_VUS,
  },
};

function scenarioFor(profile) {
  if (!SCENARIOS[profile]) throw new Error(`PROFILE must be ramp or soak, not ${profile}`);
  return SCENARIOS[profile];
}

export const options = {
  // setup() logs in every test user, one after the other: a password hash costs about 300 ms of CPU on the dev pod,
  // so 200 users take a minute or more, and k6 stops a setup after 60 seconds by default
  setupTimeout: '10m',
  scenarios: { mixed: scenarioFor(PROFILE) },
  thresholds: {
    // an answer that is an error is never "fast enough"; a run that fails this much is stopped
    http_req_failed: [{ threshold: 'rate<0.02', abortOnFail: true, delayAbortEval: '60s' }],
    'http_req_duration{name:feed}': ['p(95)<500', 'p(99)<1000'],
    'http_req_duration{name:like}': ['p(95)<400'],
    'http_req_duration{name:unlike}': ['p(95)<400'],
    // not a pass line, only there so the summary shows the login apart: a password hash costs about 300 ms of CPU, and
    // the global http_req_duration is mostly these logins of setup(), not the feed
    'http_req_duration{name:login}': ['p(95)<5000'],
    'http_req_duration{name:comment}': ['p(95)<500'],
    'http_req_duration{name:search posts}': ['p(95)<600'],
    'http_req_duration{name:search users}': ['p(95)<600'],
    'http_req_duration{name:create post}': ['p(95)<600'],
    dropped_iterations: ['count<1'], // k6 could not start an iteration in time: it ran out of VUs, the test rig is the limit
  },
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

const WORDS = ['kopi', 'susu', 'hujan', 'senja', 'jalan', 'cerita', 'pagi', 'buku', 'musik', 'rumah', 'kota', 'laut'];
const pick = (list) => list[Math.floor(Math.random() * list.length)];

export function setup() {
  const sessions = loginAll();
  // posts to like and comment on: the first pages of a few users' home feeds
  const postIds = new Set();
  for (const session of sessions.slice(0, 20)) {
    const page = dataOf(request('GET', '/posts?size=20', { token: session.token, name: 'setup feed' }));
    (page && page.content ? page.content : []).forEach((post) => postIds.add(post.id));
  }
  if (postIds.size === 0) fail('no posts found: run seed.js first');
  return { sessions, postIds: [...postIds] };
}

export default function (data) {
  const session = sessionFor(data.sessions);
  const roll = Math.random();
  if (roll < 0.70) feed(session);
  else if (roll < 0.85) like(session, data.postIds);
  else if (roll < 0.90) comment(session, data.postIds);
  else if (roll < 0.95) search(session);
  else createPost(session);
}

// the first page and then up to four more, following the cursor like the apps do
function feed(session) {
  let cursor = null;
  const pages = 1 + Math.floor(Math.random() * 5);
  for (let page = 0; page < pages; page++) {
    const response = request('GET', `/posts?size=10${cursor ? `&cursor=${encodeURIComponent(cursor)}` : ''}`, { token: session.token, name: 'feed' });
    if (!check(response, { 'feed 200': (r) => r.status === 200 })) return;
    const body = dataOf(response);
    cursor = body ? body.nextCursor : null;
    if (!cursor) return;
  }
}

// a like and its unlike, so every iteration leaves the post as it found it
function like(session, postIds) {
  const id = pick(postIds);
  check(request('POST', `/posts/${id}/like`, { token: session.token, name: 'like' }), { 'like 2xx': (r) => r.status >= 200 && r.status < 300 });
  check(request('DELETE', `/posts/${id}/dislike`, { token: session.token, name: 'unlike' }), { 'unlike 2xx': (r) => r.status >= 200 && r.status < 300 });
}

function comment(session, postIds) {
  const response = request('POST', `/posts/${pick(postIds)}/comments`, {
    token: session.token,
    name: 'comment',
    body: { content: `${pick(WORDS)} ${pick(WORDS)} ${Math.random().toString(36).slice(2, 6)}` },
  });
  check(response, { 'comment 2xx': (r) => r.status >= 200 && r.status < 300 });
}

function search(session) {
  const q = pick(WORDS);
  check(request('GET', `/posts/search?q=${q}&size=10`, { token: session.token, name: 'search posts' }), { 'search posts 200': (r) => r.status === 200 });
  check(request('GET', `/users/search?q=${session.username.slice(0, 6)}&size=10`, { token: session.token, name: 'search users' }), { 'search users 200': (r) => r.status === 200 });
}

function createPost(session) {
  const response = request('POST', '/posts', {
    token: session.token,
    name: 'create post',
    body: { caption: `${pick(WORDS)} ${pick(WORDS)} #${pick(WORDS)} ${Math.random().toString(36).slice(2, 8)}` },
  });
  check(response, { 'post 200': (r) => r.status === 200 });
}
