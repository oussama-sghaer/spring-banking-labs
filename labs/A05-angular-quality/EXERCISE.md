# A05 — Quality you can show: exercise

## Goal

Make your A01-A04 code demonstrably good: component tests with coverage per lab, WCAG 2.2 AA on every page, a
keyboard-only payment, a French build that cannot ship untranslated, a tight bundle budget with lazy labs, and a
production CSP.

## Before you start

- Work on a branch, with a pull request at the end: [way of working](../../docs/WAY-OF-WORKING.md).

```bash
cd angular
npm run check:a05     # three parts: coverage, production build, browser checks; all fail on the provided code
```

`npm run check:a01` to `check:a04` must pass first: A05 checks your pages.

## The contract

| Part | Expected |
|---|---|
| coverage (`scripts/a05-quality.mjs coverage`) | `ng test --coverage` passes; for each of `a01-foundations`, `a02-payments`, `a03-security`, `a04-realtime`: line coverage ≥ 80 % and at least one spec that uses `@testing-library/angular` |
| production build (`scripts/a05-quality.mjs build`) | production budget `initial` with `maximumError` ≤ 400kB; `security.autoCsp: true`; `i18n.locales.fr` with an XLIFF file holding ≥ 20 translations; `i18nMissingTranslation: "error"`; `ng build --configuration production --localize` passes; the fr `index.html` has `lang="fr"` and a CSP meta tag; no file of the four lab folders in the initial chunks |
| A05.1 axe | No serious or critical violation (WCAG 2.0/2.1/2.2 A and AA tags) on the accounts, transactions, payment (also with errors shown), tracker, sign-in and back-office pages |
| A05.2 skip link | The first Tab focuses a visible "Skip to main content" link; Enter moves the focus to `<main>` |
| A05.3 keyboard | The A02 payment can be filled, reviewed and confirmed with Tab, typing and Enter only; every focused element shows an outline of at least 2px |
| A05.4 live regions | The A04 status is in a polite live region (`aria-live="polite"` or `role="status"`); a failed Review announces something (`role="alert"`) |

## Steps

1. **Component tests**: one Testing Library spec per lab, starting with the page that has the most logic
   (A02 pay page, A04 tracker with a stubbed `EventSource`). Run
   `node scripts/a05-quality.mjs coverage` and open `coverage/banking-ui` to see what is not covered.
2. **Accessibility**: run `npx playwright test e2e/a05 -g A05.1`, fix what axe reports, then add the skip link
   (`app.html`, a `tabindex="-1"` on `<main>`), the live regions, and an error summary on Review.
3. **i18n**: `@angular/localize` is installed; add the polyfill (`@angular/localize/init`, build and test) and the
   `@angular/localize` types, mark the texts with `i18n`, run `npx ng extract-i18n --output-path src/locale`, copy
   `messages.xlf` to `messages.fr.xlf`, add `target-language="fr"` and a `<target>` per message.
4. **Build**: set the budgets from your measured initial size (run a production build first), turn on `autoCsp`,
   build with `--localize`, and serve `dist/banking-ui/browser/fr` to look at it.
5. Run `npm run check:a05` until all three parts pass.

## Done when

- [ ] `npm run check:a05` prints `coverage PASS, production build PASS, browser checks PASS`.
- [ ] README: your coverage per lab, the initial bundle size and the largest lazy chunk, a screenshot of the French
      build, and what you found with a screen reader that axe did not.
- [ ] Merged into `main` through your own pull request.

## Measure and record (README.md)

| Metric | How |
|---|---|
| Line coverage per lab | `coverage/banking-ui/coverage-summary.json` |
| Initial bundle (raw and estimated transfer) | `ng build --configuration production` output |
| axe violations before and after, by impact | A05.1 output on your first run |
| Lighthouse performance and accessibility on the fr build | Chrome DevTools → Lighthouse (desktop), or LedgerFlow's `perf/lighthouse` script |

## Stretch goals

- Plurals and ICU expressions ("1 transaction", "2 transactions") with `i18n` and their French forms.
- A third locale (Arabic, right to left) and the layout fixes it needs.
- `@defer (on viewport)` for the transaction table and the effect on the initial bundle.

## How to verify

Expected first output on the provided code: the coverage part fails (no component specs, A01-A04 not done), the
build part fails on the budget, CSP and i18n checks, and the 4 browser checks fail waiting for your pages.
