# A03 — Securing a banking SPA: exercise

## Goal

Fix the provided authentication code and build the pages under `/a03` so that tokens stay in memory and go only
to the bank API, expiry is handled with one shared refresh, roles decide which routes exist, a sign-in cannot
redirect elsewhere, hostile text stays text, and a strict CSP is sent and respected.

## Before you start

- Work on a branch, with a pull request at the end: [way of working](../../docs/WAY-OF-WORKING.md).

```bash
cd angular
npm run check:a03           # 5 unit specs + 9 browser checks; all fail on the provided code
```

Mock users (dummy local password `lab-password`): `celine` (customer) and `agent` (back office). Hooks used by the
checks: `tokenTtlSeconds` and `refreshFails` in `POST http://localhost:3000/__mock/config`.

## What is wrong with the provided code

| # | Where | Problem |
|---|---|---|
| 1 | `auth.service.ts` | Tokens are written to `localStorage` |
| 2 | `auth.interceptor.ts` | The token is added to every request, including the third-party rates API |
| 3 | `auth.interceptor.ts` / `auth.service.ts` | No refresh: an expired token breaks the app; `refresh()` throws |
| 4 | `auth.service.ts` | `logout()` only clears the client; the server session stays valid |
| 5 | `a03-security/role.guard.ts` | Guards let everyone in |
| 6 | `a03-security/remittance.ts` | `bypassSecurityTrustHtml` on text that other people write |

## The contract

| Where | Expected |
|---|---|
| `src/app/core/auth/auth.spec.ts` (provided) | No web storage; token only for the API origin; one refresh (`POST /auth/refresh {refresh_token}`) shared by concurrent 401s, request retried once with the new token; refresh failure signs out and the error reaches the caller |
| `/a03/login` | Labelled "Username" and "Password" inputs, button `sign-in`, `login-error` on wrong credentials; then go to `returnUrl` if it is a path inside the app (`/…`, not `//…`), else `/a03` |
| `/a03` | Signed-in users only (else `/a03/login?returnUrl=%2Fa03`); `profile-name` from `GET /api/v1/me`; `account-count` from `GET /api/v1/accounts`; button `reload` that reloads both at once; button `logout`; the provided `<app-rates-widget />` |
| refresh failure | The session is cleared and the user lands on `/a03/login?returnUrl=<where they were>` |
| logout | `POST /auth/logout` with the token, session cleared, back to `/a03/login` |
| `/a03/back-office/accounts/:id?q=` | `canMatch` with `requireRole('back-office')`: signed-out → sign in with `returnUrl`; customer → `/a03/forbidden` with no back-office API call; agent → `bo-owner`, `bo-iban` (groups of four) from `GET /api/v1/back-office/accounts/:id`, and the account's transactions matching `q` rendered with `<app-remittance [text] [term]>` |
| remittance | Text stays text (`<b>now</b>` is shown literally, no `img`/`b` elements created) and the term is wrapped in `<mark>` |
| CSP | The dev server (`angular.json` → `serve.options.headers`) sends a `Content-Security-Policy` with `default-src 'self'`, a `script-src` without `'unsafe-inline'`, `'unsafe-eval'` or `*`, `object-src 'none'`, `base-uri 'self'`, `frame-ancestors 'none'` and a `connect-src` without `*`; the app shows no CSP violation |

## Steps

1. **AuthService**: memory only; `refresh()` with one in-flight promise and rotation; `logout()` calls the server.
2. **Interceptor**: exact-origin check, skip `/auth/token` and `/auth/refresh`, on 401 refresh once and retry,
   on refresh failure navigate to sign in. Run `npx ng test --watch=false --include=src/app/core`.
3. **Guards**: `requireSignedIn` and `requireRole` returning URL trees.
4. **Pages**: login (with a safe `returnUrl`), the security home, the back-office account page.
5. **XSS**: rewrite `remittance.ts` without `bypassSecurityTrust*` and without building HTML strings.
6. **CSP**: add the header, open DevTools Console, fix what it blocks (without loosening `script-src`).
7. Run `npm run check:a03` until everything passes.

## Done when

- [ ] `npm run check:a03` prints `unit specs PASS, browser checks PASS`.
- [ ] README: the six problems with your fix for each, the CSP you send, and the token-storage trade-off you chose
      (memory vs BFF) with one sentence on what LedgerFlow does.
- [ ] Merged into `main` through your own pull request.

## Measure and record (README.md)

| Metric | How |
|---|---|
| Refresh calls for 2 concurrent 401s, before and after your fix | `GET http://localhost:3000/__mock/requests?path=/auth/refresh` |
| Requests to port 3001 carrying `Authorization` | `GET http://localhost:3000/__mock/requests?path=/rates` |
| Size of the back-office lazy chunk | `npx ng build` output |
| CSP report | Chrome DevTools → Application → Frames → Content Security Policy |

## Stretch goals

- Production CSP: `"security": { "autoCsp": true }` in the build options, serve `dist/` with the header, and compare.
- Sign the user out in every open tab (`BroadcastChannel`).
- Idle timeout with a warning dialog (banks typically sign out after 5 to 15 minutes).

## How to verify

Expected first output on the provided code: the 5 unit specs fail (web storage, token sent to other origins,
`TODO(A03)` refresh), and the 9 browser checks fail (no redirect to sign in, missing elements, no CSP header).
