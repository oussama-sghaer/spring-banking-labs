# A01 — Angular foundations for banking UIs: exercise

## Goal

Build the accounts overview and the transaction list of a bank customer against the mock bank API: balances
formatted from minor units, server-side pages, a debounced search where the newest query always wins, and
explicit loading, error and empty states.

## Before you start

- Work on a branch, with a pull request at the end: [way of working](../../docs/WAY-OF-WORKING.md).

```bash
cd angular
npm ci                      # once for all Angular labs
npm run install-browsers    # Playwright's Chromium, once
npm run check:a01           # 4 unit specs + 7 browser checks; all fail on the provided code
```

`npm start` serves the app on http://localhost:4300 and `npm run mock-api` starts the mock bank API on
http://localhost:3000 (synthetic data; the mock customer `celine` is signed in automatically on A01 pages). The
checks start both themselves.

## The contract

| Where | `data-testid` and behaviour |
|---|---|
| `src/app/a01-foundations/money.ts` | `minorUnits`, `formatMoney`, `parseMoney` as specified in `money.spec.ts` (EUR, TND, JPY, en-US, fr-FR) |
| `/a01/accounts` | one `account` per account, containing `account-name`, `account-balance` (formatted, e.g. `€48,146.58`) and a link to `/a01/accounts/:id` |
| `/a01/accounts/:id` | `tx-row` rows (20 per page) each with a `tx-amount`; `total` (all matches); `page-info` ("Page 1 of 12"); `prev` (disabled on page 1) and `next` buttons |
| search | an input `search` with a visible label; 300 ms debounce; one request per settled query; a new search starts from page 1; a slower earlier answer never replaces a newer one |
| states | `loading` while a request runs; `error` with a `retry` button on failure; `empty` when there is no match |

API (mock): `GET /api/v1/accounts`, `GET /api/v1/accounts/{id}/transactions?q=&page=&size=` → `{ total, page,
size, items }`. Models in `src/app/core/models.ts`, base URL from the `API_BASE_URL` token.

## Steps

1. **Money.** Implement `money.ts` until `npx ng test --watch=false --include=src/app/a01-foundations` passes.
   Use integers and `Intl` only.
2. **Accounts.** A small service or the component itself calls `GET /api/v1/accounts` with typed `HttpClient`;
   show the list with `@for ... track`.
3. **Transactions.** One `criteria` signal (`q`, `page`), one request stream with `switchMap`, a state union.
4. **Search.** A typed-text signal, `debounceTime(300)` and `distinctUntilChanged`, setting `{ q, page: 0 }`.
5. **States.** Loading, error with retry, empty. Then run `npm run check:a01` until everything passes.

## Done when

- [ ] `npm run check:a01` prints `unit specs PASS, browser checks PASS`.
- [ ] `labs/A01-angular-foundations/README.md` explains your state model and why `switchMap`, with a screenshot.
- [ ] Merged into `main` through your own pull request.

## Measure and record (README.md)

| Metric | How |
|---|---|
| Requests sent while typing "rent payments" quickly | DevTools Network, or `GET http://localhost:3000/__mock/requests?path=/api/v1/accounts` |
| Initial bundle and the A01 lazy chunk size | `npx ng build` output |
| Change detection: components checked on one keystroke | Angular DevTools profiler |

## Stretch goals

- Sort by date or amount (server-side: add the parameter to the mock API first).
- Keep `q` and `page` in the URL query string so a refresh or a shared link keeps the view.
- Virtual scrolling (CDK) instead of pages, and compare.

## How to verify

Expected first output on the provided code: the 4 money specs fail with `TODO(A01)`, and the 7 browser checks
fail on missing elements (`account`, `tx-row`, `error`, `loading`).
