# A03 — Securing a banking SPA: course

> Read this before EXERCISE.md. Time: about 5 hours. Workspace `angular/`. Same week as L04 (Spring Security
> resource server) and LedgerFlow M02 (Keycloak, Code + PKCE), whose portal applies these rules.

## 1. Why it exists

A single-page app runs on a machine you do not control: anything in it can be read, and any script that runs in
its origin can act as the user. Banks therefore ask front-end engineers about the OWASP risks that land in the
browser: where tokens live, who receives them, how expiry is handled, how roles shape what is even downloaded,
XSS through data that customers or counterparties write, open redirects after sign-in, and Content Security
Policy. The provided auth code in `src/app/core/auth` works, and is wrong in six ways. You fix it.

## 2. Vocabulary

| Term | Meaning |
|---|---|
| Access token / refresh token | Short-lived proof sent with API calls / longer-lived secret used only to get new access tokens |
| Rotation | Each refresh token works once; the response carries a new one (reuse is a theft signal) |
| Single-flight refresh | Concurrent 401s wait for one shared refresh instead of each starting their own |
| Interceptor | A function every `HttpClient` request passes through (`HttpInterceptorFn`) |
| `canMatch` / `canActivate` | Route guards: `canMatch` decides whether a route (and its lazy chunk) is even considered |
| XSS | Cross-site scripting: attacker text ends up executed as HTML/JS in your origin |
| `bypassSecurityTrust*` | Angular's way to turn its sanitizer off for one value: only for values you produced yourself |
| Open redirect | `?returnUrl=https://evil.example` used after sign-in to send users to a phishing page |
| CSP | `Content-Security-Policy` header: which sources may run scripts, load styles, connect, frame the page |
| BFF | Backend-for-frontend: the server keeps tokens and the browser only has an `HttpOnly` session cookie |

## 3. How it works

```mermaid
sequenceDiagram
    participant C as Component
    participant I as authInterceptor
    participant S as AuthService
    participant API as Bank API (localhost:3000)
    C->>I: GET /api/v1/me and GET /api/v1/accounts
    I->>API: both with Bearer (expired)
    API-->>I: 401, 401
    I->>S: refresh() (first caller starts it)
    I->>S: refresh() (second caller gets the same promise)
    S->>API: POST /auth/refresh {refresh_token} (once)
    API-->>S: new access + new refresh token
    I->>API: both requests retried once with the new token
    Note over I: refresh fails: clear the session, go to /a03/login?returnUrl=...
```

### 3.1 Where the token lives

`localStorage` is readable by every script in the origin, so one XSS steals a token that outlives the tab. Keep
tokens in memory (a signal in a service): a reload then needs a new sign-in or a silent one. The strongest
option is a BFF, where the browser never sees a token; LedgerFlow's portal uses Keycloak with Code + PKCE and
in-memory tokens, a common middle ground. Name the trade-off in interviews: memory + short TTL + rotation, or
BFF.

### 3.2 Who receives the token

An interceptor that adds `Authorization` to every request leaks it to analytics, CDNs and third-party APIs.
Compare the request's **origin** (`new URL(url).origin`) with the API origin; prefix checks like
`url.startsWith('http://localhost:3000')` also match `http://localhost:30001` and
`http://localhost:3000.evil.example`.

### 3.3 Guards are for the user, the API is for security

`canMatch` with a role check means a customer never downloads the back-office chunk and sees a clear
"forbidden" page; the API must still answer 403 (it does: the guard only saves a round trip and a confusing
screen). A signed-out user gets a redirect to sign in with a `returnUrl`; accept only same-app paths (`/x`, not
`//x`, `https:`, `javascript:`).

### 3.4 Untrusted text

Remittance information, beneficiary names and chat messages are written by other people. Angular escapes
`{{ }}` and sanitizes `[innerHTML]`; `bypassSecurityTrustHtml` switches that off. Highlighting a search term
does not need HTML: split the text into parts and render `<mark>` for the matching ones in the template.

### 3.5 CSP

A strict policy (`script-src 'self'`, no `'unsafe-inline'` or `'unsafe-eval'`, `object-src 'none'`,
`base-uri 'self'`, `frame-ancestors 'none'`, a `connect-src` that lists your APIs) turns many XSS bugs into
blocked requests. For production builds Angular can generate hashes for its inline loader (`"security":
{"autoCsp": true}` in `angular.json`); in development, the dev server's `headers` option sends the policy.

## 4. Annotated examples

### 4.1 Origin-scoped interceptor with one retry

```ts
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const auth = inject(AuthService);
  if (!isApiCall(req.url, inject(API_BASE_URL)) || isTokenEndpoint(req.url)) return next(req);
  return next(withToken(req, auth.token())).pipe(
    catchError((e: HttpErrorResponse) => e.status !== 401 ? throwError(() => e)
      : from(auth.refresh()).pipe(switchMap((token) => next(withToken(req, token))))),   // once, never a loop
  );
};
```

### 4.2 Single-flight refresh

```ts
refresh(): Promise<string> {
  this.inFlight ??= this.callRefreshEndpoint().finally(() => (this.inFlight = null));
  return this.inFlight;
}
```

### 4.3 A role guard that returns a URL tree

```ts
export const requireRole = (role: string): CanMatchFn => () => {
  const auth = inject(AuthService);
  const router = inject(Router);
  if (!auth.signedIn()) return router.createUrlTree(['/a03/login'], { queryParams: { returnUrl: /* the URL asked for */ } });
  return auth.hasRole(role) || router.createUrlTree(['/a03/forbidden']);
};
```

## 5. Common mistakes

| Mistake | Consequence | Fix |
|---|---|---|
| Tokens in `localStorage` | Any XSS steals a long-lived session | Memory, short TTL, rotation; or BFF |
| Token added to every request | Token leaks to third parties | Exact origin check |
| Each 401 starts its own refresh | With rotation, the second refresh fails and signs the user out | One shared promise |
| Retrying forever on 401 | Request storms, locked accounts | Retry once, then sign out |
| Guards as the only check | Anyone can call the API directly | The API enforces roles; guards are UX |
| `bypassSecurityTrustHtml` on user data | Stored XSS | Template parts, or Angular's sanitizer |
| `router.navigateByUrl(returnUrl)` unchecked | Open redirect after sign-in | Accept `/path` only |
| Logout that only clears the client | Stolen refresh tokens stay valid | Call the server's logout / revoke |
| CSP with `'unsafe-inline'` scripts | CSP gives almost no XSS protection | Hashes/nonces (`autoCsp`) |

## 6. Interview questions

1. **Where do you store tokens in an SPA?** Memory, short-lived, rotated refresh; or a BFF with an `HttpOnly`, `SameSite` cookie; never `localStorage` for a bank.
2. **How does your interceptor avoid leaking tokens?** It compares the exact origin with the API's.
3. **Two requests get 401 at once: what happens?** One shared refresh, both retried once; if the refresh fails, sign out.
4. **Are route guards security?** No: they shape the UI and lazy loading; the API enforces access.
5. **How does Angular protect against XSS, and how do you break it?** Interpolation escapes, `[innerHTML]` is sanitized; `bypassSecurityTrust*` and direct DOM writes break it.
6. **What does a good CSP for an Angular app look like?** As in 3.5, with `autoCsp` hashes in production.

## 7. Further reading

1. Angular guide, Security: https://angular.dev/best-practices/security
2. OWASP Cheat Sheet, HTML5 Security (local storage): https://cheatsheetseries.owasp.org/cheatsheets/HTML5_Security_Cheat_Sheet.html
3. IETF draft, OAuth 2.0 for Browser-Based Applications: https://datatracker.ietf.org/doc/draft-ietf-oauth-browser-based-apps/
4. OWASP Cheat Sheet, Unvalidated Redirects and Forwards: https://cheatsheetseries.owasp.org/cheatsheets/Unvalidated_Redirects_and_Forwards_Cheat_Sheet.html
5. MDN, Content Security Policy: https://developer.mozilla.org/docs/Web/HTTP/Guides/CSP
