# A05 — Quality you can show: testing, accessibility, i18n and performance: course

> Read this before EXERCISE.md. Time: about 6 hours. Workspace `angular/`, A01-A04 done (A05 works on your own code
> from those labs). Same week as L11 and LedgerFlow M11/M12 (budgets, Lighthouse, axe scan of the portal).

## 1. Why it exists

Anyone can make a page work on their own machine. What separates a senior front-end engineer in a bank is what
happens around the feature: component tests that survive refactoring, a UI that a blind customer can use with a
screen reader (the European Accessibility Act has applied to banking services since June 2025), a French
version that is not a fork, a bundle that stays small as features pile up, and a production build with a strict
CSP. This lab turns the four labs you built into something you can demonstrate with numbers.

## 2. Vocabulary

| Term | Meaning |
|---|---|
| Testing Library | Tests that find elements the way users do (label, role, text) and act with `userEvent`; no component internals |
| Coverage | Share of lines/branches run by tests: a floor that finds untested code, not a goal in itself |
| axe | An accessibility rules engine (Deque); `@axe-core/playwright` runs it in a real browser |
| WCAG 2.2 AA | The accessibility level required by EU law (EN 301 549) |
| Skip link | The first focusable link, "Skip to main content", for keyboard and screen-reader users |
| Live region | `aria-live` / `role="status"` / `role="alert"`: content changes that screen readers announce |
| `@angular/localize` | Angular's built-in i18n: `i18n` attributes, `ng extract-i18n`, XLIFF files, one build per locale |
| Budget | A size limit in `angular.json`; the build fails above `maximumError` |
| Initial bundle | What the browser must download before the first screen; lazy routes are not in it |
| `autoCsp` | Angular generates a CSP with hashes for its own inline loader in production builds |

## 3. How it works

```mermaid
flowchart LR
    T[Component specs<br/>Testing Library + Vitest] --> C[coverage per lab >= 80 %]
    I[i18n attributes] --> X[ng extract-i18n] --> F[messages.fr.xlf] --> B
    B[ng build --localize<br/>budgets, autoCsp] --> D[dist/en-US, dist/fr]
    B --> S[stats: initial chunks without lab code]
    D --> A[Playwright + axe<br/>keyboard, skip link, live regions]
```

### 3.1 Test like a user

`render(PayPage, { providers })`, then `screen.getByLabelText(/iban/i)`, `userEvent.type`, `userEvent.click`.
Backend calls go to `HttpTestingController`; time-based code uses real short waits or fake timers; browser APIs
that jsdom lacks (`EventSource`) are stubbed with `vi.stubGlobal`. A test that only passes because of a CSS class
name or a private field will break on the next refactor.

### 3.2 Accessibility is a feature with tests

axe finds about half of the real problems (missing labels, contrast, ARIA misuse). The rest needs scripted
checks: the skip link, a full keyboard journey with a visible focus, live regions for status changes and errors,
and a screen-reader session by you (NVDA or Narrator).

### 3.3 Two languages, one code base

Mark texts with `i18n` (templates) or `$localize` (code), extract to XLIFF, translate, and build every locale
with `--localize`: Angular inlines the texts at build time and sets `<html lang>`. Make missing translations an
error so a new English string cannot ship untranslated. Dates and amounts follow the locale through `Intl`, as in A01.

### 3.4 Size is a budget

Every lab is a lazy route group, so a customer who only checks balances never downloads the back office.
Budgets turn "the bundle grew" into a failed build; the stats file shows what went into the initial chunks.

## 4. Annotated examples

### 4.1 A component test

```ts
it('shows field errors, then sends with an idempotency key', async () => {
  await render(PayPage, { providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
  await userEvent.click(screen.getByRole('button', { name: /review/i }));
  expect(await screen.findByTestId('amount-error')).toBeTruthy();
  // ...fill the form, flush the beneficiary lookup, confirm, assert the POST and its Idempotency-Key header
});
```

### 4.2 axe in Playwright

```ts
const { violations } = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21aa', 'wcag22aa']).analyze();
expect(violations.filter((v) => v.impact === 'serious' || v.impact === 'critical')).toEqual([]);
```

### 4.3 i18n configuration (`angular.json`)

```json
"i18n": { "sourceLocale": "en-US", "locales": { "fr": "src/locale/messages.fr.xlf" } },
"build": { "options": { "i18nMissingTranslation": "error", "polyfills": ["@angular/localize/init"] } }
```

## 5. Common mistakes

| Mistake | Consequence | Fix |
|---|---|---|
| Testing private methods or CSS classes | Tests break on refactors, miss real bugs | Labels, roles, text |
| Chasing 100 % coverage | Tests that assert nothing | A floor per area, plus meaningful assertions |
| `div` with `(click)` as a button | Not focusable, not announced | `<button>` |
| `outline: none` | Keyboard users get lost | A visible `:focus-visible` style |
| Status updated silently | Screen-reader users never hear "COMPLETED" | `aria-live="polite"`, `role="alert"` for errors |
| Translating with a JSON map at runtime only | No build-time check, missing texts ship | `@angular/localize` + `i18nMissingTranslation: error` |
| A static import of a lazy page | The page lands in the initial bundle | `loadComponent` / `loadChildren` only |
| Budgets left at the `ng new` defaults (1 MB) | Nothing stops growth | Set them from your measured size plus a margin |

## 6. Interview questions

1. **How do you test Angular components?** Testing Library with Vitest (or Jest), user-level queries, `HttpTestingController`, few mocks; Playwright for journeys.
2. **How do you know your UI is accessible?** axe in CI, keyboard and screen-reader checks, live regions, WCAG 2.2 AA as the target.
3. **How does Angular i18n work?** Compile-time: extract, translate XLIFF, one build per locale; `$localize` in code; locale-aware pipes and `Intl`.
4. **How do you keep an Angular app fast?** Lazy routes, budgets in CI, `@defer` for heavy parts, OnPush/signals, measuring with Lighthouse and the build stats.
5. **Jest or Vitest?** Since Angular 21 the CLI's unit-test builder uses Vitest by default; Jest still works through community builders. The skills transfer, as both are Jest-style APIs.

## 7. Further reading

1. Testing Library, Angular: https://testing-library.com/docs/angular-testing-library/intro/
2. Angular guide, Internationalization: https://angular.dev/guide/i18n
3. Deque, axe-core rules: https://dequeuniversity.com/rules/axe/
4. W3C, WCAG 2.2: https://www.w3.org/TR/WCAG22/
5. Angular guide, Build budgets and `autoCsp`: https://angular.dev/tools/cli/build
