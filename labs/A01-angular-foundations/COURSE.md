# A01 — Angular foundations for banking UIs: course

> Read this before EXERCISE.md. Time: about 4 hours. Tools: Node 24, Angular 22.3.3 (CLI 22.3.2), TypeScript
> 6.0.3, RxJS 7.8.2, Vitest 5.1.2 (the CLI's unit-test runner), Playwright 1.66.0 (all checked on 2026-12-17).
> Workspace: `angular/` at the repository root (shared by labs A01-A05). Same week as L02 and LedgerFlow M02.

## 1. Why it exists

Bank front ends are lists, numbers and forms that must never lie: a balance shown with the wrong decimals, a
search that displays the answer to an older query, or a spinner that never ends are incidents, not cosmetics.
Interviewers for Angular roles in banks ask about signals versus RxJS, change detection, typed HTTP, and how you
handle money and slow APIs. This lab builds the two screens every banking app has (accounts, transactions) with
the patterns you will reuse in LedgerFlow's portal.

## 2. Vocabulary

| Term | Meaning |
|---|---|
| Standalone component | A component that declares its own `imports`; no NgModule (the default since Angular 19) |
| Signal / `computed` / `effect` | A reactive value; a value derived from signals; a side effect that reruns when signals change |
| Zoneless | Angular 21+ default: change detection runs when signals, events or `markForCheck` say so, not after every async task (no zone.js) |
| `OnPush` | A component is checked only when its inputs, signals or events change |
| Control flow | `@if`, `@for (x of xs; track x.id)`, `@switch`, `@defer` in templates |
| `toSignal` / `toObservable` | Bridges between RxJS streams and signals (`@angular/core/rxjs-interop`) |
| `switchMap` | Maps each value to a new request and **cancels** the previous one (the right choice for search) |
| `debounceTime` | Waits for a pause in typing before emitting |
| Minor units | Integer amounts in the smallest unit (cents): `123456` EUR = €1,234.56. TND has 3 decimals, JPY 0 |
| Server-side pagination | The API returns one page plus the total; the UI asks for the next page |

## 3. How it works

```mermaid
flowchart LR
    I[search input] -->|typed signal| D[debounceTime 300]
    D --> C[criteria signal: q, page]
    P[prev / next] --> C
    R[retry] --> C
    C -->|toObservable| S[switchMap: GET transactions?q&page&size]
    S -->|startWith loading, catchError error| ST[state signal]
    ST --> T[template: loading / error / empty / rows / pager]
```

### 3.1 Signals for state, RxJS for time

Signals are the simplest way to hold state that the template reads. RxJS is still the best tool for things that
happen over time: debouncing, cancelling an in-flight request, retrying. Keep both: state in signals, time in
streams, and convert at the border with `toSignal` and `toObservable`. Represent the request as **one state
value** (`loading | error | ok`), so the template cannot show a spinner and an error at the same time.

### 3.2 One change, one request

If the query and the page are two separate signals, resetting the page on a new search changes two signals and
fires two requests. Put everything that defines a request in one signal (`{ q, page }`) and change it once.

`toObservable` also emits the signal's current value: a debounced search box emits `''` 300 ms after the page
opens. If that resets the criteria, a user who clicked Next in the meantime is sent back to page 1 and a second
request goes out. Change the criteria only when the query really changed.

### 3.3 Money

Never use floating point for money: `0.29 * 100` is `28.999999999999996`. Keep integers in minor units from the
API to the screen, and let `Intl.NumberFormat` format them in the user's locale; the number of minor digits
comes from `Intl` too (`resolvedOptions().maximumFractionDigits`). Parse what a person types with the locale's
group and decimal separators, and reject ambiguous input ("12,34" in en-US) instead of guessing.

## 4. Annotated examples

### 4.1 A request as a signal of state

```ts
readonly state = toSignal(
  toObservable(this.criteria).pipe(
    switchMap(({ q, page }) => this.http.get<Page<Transaction>>(url, { params: { q, page, size: 20 } }).pipe(
      map((page) => ({ status: 'ok', page }) as const),
      catchError(() => of({ status: 'error' } as const)),
      startWith({ status: 'loading' } as const),           // every new request starts in "loading"
    )),
  ),
  { initialValue: { status: 'loading' } as const },
);
```

### 4.2 Control flow with tracking

```html
@for (t of page.items; track t.id) {
  <tr data-testid="tx-row"><td>{{ t.counterparty }}</td><td>{{ fmt(t.amountMinor, t.currency) }}</td></tr>
} @empty {
  <p data-testid="empty">No transactions match.</p>
}
```

### 4.3 Route parameters as inputs

`provideRouter(routes, withComponentInputBinding())` binds `:id` to `readonly id = input.required<string>()`.

## 5. Common mistakes

| Mistake | Consequence | Fix |
|---|---|---|
| `mergeMap` or nested `subscribe` for search | An old, slow answer overwrites the new one | `switchMap` |
| Two signals for one request | Duplicate requests, flicker | One criteria signal |
| `amount / 100` and `toFixed(2)` | Rounding errors, wrong decimals for TND/JPY | Integers + `Intl` |
| Loading the whole list and paging in the browser | Slow, memory, stale totals | Server-side pagination |
| A boolean `loading` next to `error` and `data` | Impossible states shown together | One state union |
| Subscribing in components without cleanup | Leaks after navigation | `toSignal`, `takeUntilDestroyed`, `async` pipe |
| `track $index` on lists of entities | DOM reused for the wrong row | `track item.id` |

## 6. Interview questions

1. **Signals or RxJS?** Signals for synchronous state the view reads; RxJS for asynchronous flows over time (debounce, cancel, retry); bridged by `toSignal`/`toObservable`.
2. **What does `switchMap` give you in a search box?** Cancellation of the stale request, so the newest query always wins.
3. **What changed with zoneless?** No zone.js patching; Angular re-renders when signals, template events or explicit notifications change: fewer checks, simpler debugging.
4. **How do you display money correctly?** Integer minor units, currency-aware digits, `Intl.NumberFormat` with the user's locale.
5. **How do you model loading, error and empty?** One discriminated union; each case has its own template branch and test.
6. **Why `OnPush`?** Fewer checks and explicit data flow; with signals it is the natural default.

## 7. Further reading

1. Angular guide, Signals: https://angular.dev/guide/signals
2. Angular guide, RxJS interop: https://angular.dev/ecosystem/rxjs-interop
3. Angular guide, Zoneless: https://angular.dev/guide/zoneless
4. RxJS, `switchMap`: https://rxjs.dev/api/operators/switchMap
5. MDN, `Intl.NumberFormat`: https://developer.mozilla.org/docs/Web/JavaScript/Reference/Global_Objects/Intl/NumberFormat
