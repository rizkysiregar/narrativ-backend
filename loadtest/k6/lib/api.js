import http from 'k6/http';
import { check } from 'k6';
import { BASE_URL, JSON_HEADERS } from './config.js';

// Every request carries a stable `name` tag: without it a URL with an id in it (/posts/<uuid>/like) becomes a new
// metric series per post and the results are unreadable.
export function request(method, path, { token, body, name } = {}) {
  const headers = token ? { ...JSON_HEADERS, Authorization: `Bearer ${token}` } : JSON_HEADERS;
  return http.request(method, `${BASE_URL}${path}`, body === undefined ? null : JSON.stringify(body), {
    headers,
    tags: { name: name || `${method} ${path}` },
  });
}

/** The `data` of the backend's {code, message, data} envelope, or null when the answer is not JSON. */
export function dataOf(response) {
  try {
    return response.json('data');
  } catch (e) {
    return null;
  }
}

export function login(username, password) {
  const response = request('POST', '/auth/login', { body: { username, password }, name: 'login' });
  const ok = check(response, { 'login 200': (r) => r.status === 200 });
  const data = ok ? dataOf(response) : null;
  return data ? { token: data.token, userId: data.userId, username: data.username, at: Date.now() } : null;
}
