# banking-ui: the Angular workspace of labs A01-A05

One Angular 22.3.3 workspace (generated with the Angular CLI 22.3.2, checked on 2026-12-17) for the Angular track
of Spring Banking Labs. Each lab's course and exercise are in `labs/A0N-*`; its code goes in `src/app/a0N-*`.

| Path | What |
|---|---|
| `src/app/core/` | Provided: API tokens, models, and a deliberately naive auth (fixed in A03) |
| `src/app/a0N-*/` | Your code per lab (skeletons throw `TODO(A0N)` or render a TODO) |
| `mock-api/` | A mock bank API with synthetic data, zero dependencies: `npm run mock-api` (ports 3000 and 3001) |
| `e2e/a0N/` | The browser checks per lab (Playwright), provided |
| `scripts/check.mjs` | `npm run check:a0N`: unit specs + browser checks of one lab |

```bash
npm ci && npm run install-browsers   # once
npm run mock-api                     # terminal 1: http://localhost:3000 (API), http://localhost:3001 (FX rates)
npm start                            # terminal 2: http://localhost:4300
npm run check:a01                    # the checks start both servers themselves when they are not running
```

Mock users (dummy local password `lab-password`): `celine` (customer, accounts ACC-000001 and ACC-000002) and
`agent` (back office). Test hooks: `GET /__mock/requests`, `POST /__mock/config`, `POST /__mock/reset` (see
`mock-api/server.mjs`). The labs use port 4300 so they never clash with LedgerFlow's portal on 4200.
