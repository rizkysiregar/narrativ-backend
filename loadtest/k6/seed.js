// Fills dev with test data: USERS accounts (created by an admin, so no email OTP), a few posts each and a follow
// graph. Run once, before the first load test; running it again is safe (existing users are skipped, follows are
// idempotent), it only adds more posts.
//
//   k6 run -e BASE_URL=... -e ADMIN_USERNAME=... -e ADMIN_PASSWORD=... loadtest/k6/seed.js
//
// The rate limits must be lifted first (apps/narrativ-dev-loadtest in the GitOps repository).
import { check, fail } from 'k6';
import exec from 'k6/execution';
import { dataOf, login, request } from './lib/api.js';
import { PASSWORD, USERS, usernameOf } from './lib/config.js';

const POSTS_PER_USER = parseInt(__ENV.POSTS_PER_USER || '15', 10);
const FOLLOWS_PER_USER = parseInt(__ENV.FOLLOWS_PER_USER || '25', 10);
const SEED_VUS = Math.min(10, USERS);
const WORDS = ['kopi', 'susu', 'hujan', 'senja', 'jalan', 'cerita', 'pagi', 'buku', 'musik', 'rumah', 'kota', 'laut', 'gunung', 'teman'];

export const options = {
  scenarios: {
    // phase 1: the accounts and their posts
    users: { executor: 'shared-iterations', vus: SEED_VUS, iterations: USERS, maxDuration: '30m', exec: 'createUser' },
    // phase 2, once every account exists: who follows whom
    follows: { executor: 'shared-iterations', vus: SEED_VUS, iterations: USERS, maxDuration: '30m', startTime: __ENV.FOLLOW_START || '3m', exec: 'followOthers' },
  },
  thresholds: { checks: ['rate>0.99'] },
};

export function setup() {
  const adminUsername = __ENV.ADMIN_USERNAME;
  const adminPassword = __ENV.ADMIN_PASSWORD;
  if (!adminUsername || !adminPassword) fail('set ADMIN_USERNAME and ADMIN_PASSWORD');
  const response = request('POST', '/auth/admin/login', { body: { username: adminUsername, password: adminPassword }, name: 'admin login' });
  const data = dataOf(response);
  if (response.status !== 200 || !data) fail(`admin login failed: ${response.status}`);
  return { adminToken: data.token };
}

const pick = (list) => list[Math.floor(Math.random() * list.length)];
const caption = () => `${pick(WORDS)} ${pick(WORDS)} ${pick(WORDS)} #${pick(WORDS)} ${Math.random().toString(36).slice(2, 8)}`;

export function createUser(data) {
  const index = exec.scenario.iterationInTest + 1;
  const username = usernameOf(index);
  const created = request('POST', '/admin/users', {
    token: data.adminToken,
    name: 'admin create user',
    body: { username, password: PASSWORD, email: `${username}@loadtest.example`, firstName: 'Load', lastName: 'Test' },
  });
  // 400 USERNAME_ALREADY_TAKEN: created by an earlier run
  check(created, { 'user created or already there': (r) => r.status === 200 || r.status === 400 });

  const session = login(username, PASSWORD);
  if (!session) return;
  for (let p = 0; p < POSTS_PER_USER; p++) {
    const post = request('POST', '/posts', { token: session.token, body: { caption: caption() }, name: 'create post' });
    check(post, { 'post created': (r) => r.status === 200 });
  }
}

export function followOthers() {
  const index = exec.scenario.iterationInTest + 1;
  const session = login(usernameOf(index), PASSWORD);
  if (!session) return;
  const done = new Set();
  while (done.size < Math.min(FOLLOWS_PER_USER, USERS - 1)) {
    const other = 1 + Math.floor(Math.random() * USERS);
    if (other === index || done.has(other)) continue;
    done.add(other);
    const target = dataOf(request('GET', `/users/by-username/${usernameOf(other)}`, { token: session.token, name: 'user by username' }));
    if (!target) continue;
    const follow = request('POST', `/users/${target.id}/follow`, { token: session.token, name: 'follow' });
    check(follow, { 'followed': (r) => r.status === 200 });
  }
}
