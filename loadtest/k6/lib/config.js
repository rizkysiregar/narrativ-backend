// Settings shared by every script. Everything can be overridden with -e NAME=value.
export const BASE_URL = __ENV.BASE_URL || 'https://api-dev-narrativ.rizkysiregar.my.id/api/v1';
// how many test users exist (seed.js creates them) and how they are named
export const USERS = parseInt(__ENV.USERS || '200', 10);
export const PREFIX = __ENV.USER_PREFIX || 'ltuser';
export const PASSWORD = __ENV.USER_PASSWORD || 'LoadTest#2026';

export const JSON_HEADERS = { 'Content-Type': 'application/json' };

// ltuser0001 ... ltuser0200: 3 to 16 characters of [A-Za-z0-9._], as the sign-up rules want
export const usernameOf = (index) => `${PREFIX}${String(index).padStart(4, '0')}`;
