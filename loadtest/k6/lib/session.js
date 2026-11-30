import { login } from './api.js';
import { PASSWORD, USERS, usernameOf } from './config.js';

// the access token lives 15 minutes (JWTService.ACCESS_TOKEN_TTL_MS): renew well before that
const MAX_AGE_MS = 10 * 60 * 1000;

/** Logs every test user in (once, in setup) so the run itself does not pay for 200 password hashes. */
export function loginAll() {
  const sessions = [];
  for (let i = 1; i <= USERS; i++) {
    const session = login(usernameOf(i), PASSWORD);
    if (!session) {
      throw new Error(`cannot log in ${usernameOf(i)}: run seed.js first, and check BASE_URL and USER_PASSWORD`);
    }
    sessions.push(session);
  }
  return sessions;
}

/** The user this virtual user acts as, with a token that is still good. */
export function sessionFor(sessions) {
  const index = (__VU - 1) % sessions.length;
  const current = sessions[index];
  if (Date.now() - current.at > MAX_AGE_MS) {
    const fresh = login(current.username, PASSWORD);
    if (fresh) sessions[index] = fresh;
  }
  return sessions[index];
}
