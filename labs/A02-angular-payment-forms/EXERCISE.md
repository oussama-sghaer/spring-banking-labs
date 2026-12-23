# A02 — Typed reactive forms for payments: exercise

## Goal

A payment form at `/a02/pay` that validates like a bank (IBAN checksum, beneficiary directory, decimals,
balance, not your own account), shows every error accessibly next to its field, has a review step, maps the
server's problem details onto fields, and can be retried after a failure without ever booking twice.

## Before you start

- Work on a branch, with a pull request at the end: [way of working](../../docs/WAY-OF-WORKING.md).

```bash
cd angular
npm run check:a02           # 8 unit specs + 8 browser checks; all fail on the provided code
```

A01 must be done (`parseMoney`, `formatMoney`). The mock customer `celine` is signed in automatically.

## The contract

| Where | Expected |
|---|---|
| `validators.ts` | `ibanValidator`, `amountValidator`, `beneficiaryValidator`, `formatIban` as in `validators.spec.ts` |
| `problem.ts` | `applyProblem` as in `problem.spec.ts` |
| `idempotency.ts` | `IdempotencyKeys` as in `idempotency.spec.ts` (keys are `crypto.randomUUID()`) |
| `/a02/pay` fields | labelled inputs, found by their label text: "From account" (select of your accounts, ACC-000001 first), "Beneficiary IBAN", "Beneficiary name", "Amount", "Reference" |
| errors | `iban-error`, `amount-error`, `reference-error`: each an element with an `id`, referenced by its input's `aria-describedby`, with `aria-invalid="true"` on the input. Texts: invalid IBAN "…not valid…", unknown beneficiary "…not found…", own account "…account you pay from…", bad amount "…valid amount…", above balance "…balance…", server errors their `message` |
| review | button `review`: invalid → focus the first invalid field, show errors, send nothing; valid → `review-summary` with the formatted amount (`€12.34`), the beneficiary name and the IBAN in groups of four, plus `edit` and `confirm` buttons |
| send | `confirm` POSTs `/api/v1/payments` once (double click included) with an `Idempotency-Key`; 201 → `/a02/pay/done/:id` showing `payment-id`; 422 → back to the form with field errors; 503 or network error → `form-error` ("…try again…") with a `retry` button that reuses the key |
| lookup | `GET /api/v1/beneficiaries/lookup?iban=` → `{ iban, name }` or 404; a known beneficiary fills an empty "Beneficiary name" |

## Steps

1. **Pure functions first**: validators, `applyProblem`, `IdempotencyKeys`, until
   `npx ng test --watch=false --include=src/app/a02-payments` passes.
2. **The form**: a typed `FormGroup`, `updateOn: 'blur'` on the IBAN, the async lookup, a group validator for
   "not your own account", the balance from `GET /api/v1/accounts`.
3. **Errors**: one error element per field, the ARIA attributes, focus on the first invalid field on Review.
4. **Review and confirm**: a review state, a sending state that disables Confirm.
5. **Problems and retries**: map 422 onto fields (mind the pitfall in COURSE 4.3), banner and Retry otherwise.
6. Run `npm run check:a02` until everything passes. Try it with the keyboard only and with a screen reader
   (Narrator: Win + Ctrl + Enter).

## Done when

- [ ] `npm run check:a02` prints `unit specs PASS, browser checks PASS`.
- [ ] README: the state diagram of your form, how the key is reused, and a screenshot of an error.
- [ ] Merged into `main` through your own pull request.

## Measure and record (README.md)

| Metric | How |
|---|---|
| Lookups sent while typing an IBAN | `GET http://localhost:3000/__mock/requests?path=/api/v1/beneficiaries` |
| POSTs for one double-clicked confirm, and for one failed + retried payment | the same endpoint, `?path=/api/v1/payments` |
| Keyboard-only completion | number of Tab presses from the first field to Confirm |

## Stretch goals

- A "save as beneficiary" checkbox and a beneficiaries list (add the endpoint to the mock API).
- Signal Forms (experimental in Angular 21+) for the same form, and compare.
- Warn before leaving a half-filled form (`canDeactivate` guard).

## How to verify

Expected first output on the provided code: the 8 unit specs fail with `TODO(A02)`, and the 8 browser checks fail
waiting for the "From account" field.
