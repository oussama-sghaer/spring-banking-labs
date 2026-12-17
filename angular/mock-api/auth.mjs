// Mock login for the labs: JWT-shaped tokens that the mock API looks up in memory (not signed, not secure).
// A real API verifies the signature against the identity provider's keys (L02, M02); never accept alg "none".
import { randomUUID } from 'node:crypto';
import { MOCK_PASSWORD, user } from './data.mjs';

const accessTokens = new Map();
const refreshTokens = new Map();

function b64url(value) {
  return Buffer.from(JSON.stringify(value)).toString('base64url');
}

export function issue(username, ttlSeconds) {
  const u = user(username);
  const exp = Math.floor(Date.now() / 1000) + ttlSeconds;
  const accessToken = [b64url({ alg: 'none', typ: 'JWT' }),
    b64url({ sub: u.username, name: u.name, roles: u.roles, exp, jti: randomUUID() }), 'mock'].join('.');
  const refreshToken = randomUUID();
  accessTokens.set(accessToken, { username, exp });
  refreshTokens.set(refreshToken, username);
  return { access_token: accessToken, refresh_token: refreshToken, token_type: 'Bearer', expires_in: ttlSeconds };
}

export function login(username, password, ttlSeconds) {
  if (!user(username) || password !== MOCK_PASSWORD) return null;
  return issue(username, ttlSeconds);
}

/** Refresh tokens are single use (rotation): a second use of the same token fails. */
export function refresh(refreshToken, ttlSeconds) {
  const username = refreshTokens.get(refreshToken);
  if (!username) return null;
  refreshTokens.delete(refreshToken);
  return issue(username, ttlSeconds);
}

/** 'missing' | 'invalid' | 'expired' | the user. */
export function authenticate(req) {
  const header = req.headers.authorization ?? '';
  if (!header.startsWith('Bearer ')) return 'missing';
  const entry = accessTokens.get(header.slice(7));
  if (!entry) return 'invalid';
  if (entry.exp * 1000 < Date.now()) return 'expired';
  return user(entry.username);
}

export function revokeAll(username) {
  for (const [token, entry] of accessTokens) if (entry.username === username) accessTokens.delete(token);
  for (const [token, name] of refreshTokens) if (name === username) refreshTokens.delete(token);
}

export function resetAuth() {
  accessTokens.clear();
  refreshTokens.clear();
}
