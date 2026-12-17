# A02 — Typed reactive forms for payments: course

> Read this before EXERCISE.md. Time: about 4 hours. Workspace `angular/` (A01 done first: `parseMoney` and
> `formatMoney` are reused). Same week as L03 and LedgerFlow M03, whose payment page applies this lab.

## 1. Why it exists

The payment form is where a bank front end can cost real money: a typo in an IBAN, an amount parsed as 1,234
instead of 12.34, a double click that sends two transfers, a retry after a timeout that books the payment twice.
Regulators and accessibility law (the European Accessibility Act applies to banking services from June 2025)
also require that errors are announced to screen readers and that the form works with a keyboard. Interviewers
ask how you validate, how you show server errors, and how you prevent duplicates. This lab answers all three.

## 2. Vocabulary

| Term | Meaning |
|---|---|
| Typed reactive forms | `FormGroup`/`FormControl` whose value types are checked by TypeScript (`nonNullable: true`) |
| Sync / async validator | A function returning errors or `null`; the async one returns an `Observable` (server lookups) |
| Cross-field validator | A validator on the `FormGroup` comparing fields (do not pay your own account) |
| `updateOn: 'blur'` | Validate (and run async lookups) when the field loses focus, not on every key |
| IBAN mod-97 | ISO 13616 checksum: move the first 4 characters to the end, letters to numbers, remainder 97 must be 1 |
| Problem details | RFC 9457 error body: `status`, `title`, `detail`, plus `errors[]` per field on 422 |
| Idempotency-Key | A header the server uses to recognise a retry of the same request and answer it without doing it twice |
| `aria-invalid` / `aria-describedby` | Mark a field invalid and link it to its error text for assistive technology |

## 3. How it works

```mermaid
stateDiagram-v2
    [*] --> Editing
    Editing --> Editing: blur: sync validators, then async beneficiary lookup
    Editing --> Editing: Review with errors: mark touched, focus first invalid field
    Editing --> Reviewing: Review, form valid
    Reviewing --> Editing: Edit
    Reviewing --> Sending: Confirm (button disabled while sending)
    Sending --> Done: 201 (reset the key)
    Sending --> Editing: 422: field errors from problem details
    Sending --> Reviewing: 503 / network error: banner + Retry with the SAME key
```

### 3.1 Validate in three layers

1. **Shape**, synchronously: required, IBAN checksum, amount format and decimals (A01's `parseMoney`).
2. **Context**: amount against the balance, the IBAN not being the account you pay from (group validator),
   the beneficiary existing in the bank's directory (async validator, only once the IBAN is valid).
3. **The server**, always: it validates again and answers 422 with problem details. The client maps each
   `errors[].field` to its control (`setErrors({ server: message })`). Client checks are for the user's
   comfort; the server's are the law.

### 3.2 Exactly-once from a browser

A browser cannot know whether a request that timed out reached the server. The answer is an
**Idempotency-Key per attempt**: the same body keeps the same key, so a retry is recognised; a changed body is
a new payment and gets a new key; a success resets it. Disable the Confirm button while the request runs (a
double click otherwise sends two POSTs), and keep the server's idempotency as the real guarantee.

### 3.3 Accessible errors

Each error is a text element with an `id`; the input gets `aria-invalid="true"` and
`aria-describedby="<that id>"`; every input has a visible `<label for>`. When the user submits an invalid form,
move the focus to the first invalid field. Do not rely on colour alone.

## 4. Annotated examples

### 4.1 A typed form with sync, async and group validators

```ts
readonly form = new FormGroup({
  from: new FormControl('ACC-000001', { nonNullable: true }),
  iban: new FormControl('', {
    nonNullable: true,
    updateOn: 'blur',                                        // the lookup runs once per edit, not per key
    validators: [Validators.required, ibanValidator],
    asyncValidators: [beneficiaryValidator((iban) => this.directory.lookup(iban))],
  }),
  amount: new FormControl('', { nonNullable: true, validators: [Validators.required, amountValidator('EUR', () => this.balance())] }),
}, { validators: notOwnAccount(() => this.accounts()) });
```

### 4.2 The retry that cannot double-pay

```ts
send() {
  const body = this.toRequest();
  this.http.post<Payment>(url, body, { headers: { 'Idempotency-Key': this.keys.keyFor(body) } }).subscribe({
    next: (p) => { this.keys.reset(); this.router.navigate(['/a02/pay/done', p.id]); },
    error: (e: HttpErrorResponse) => this.showProblem(e.error),       // 503: Retry calls send() again
  });
}
```

### 4.3 A pitfall: errors set too early are wiped

When the form comes back on screen after the review step, each `formControlName` re-attaches and revalidates its
control, which clears errors you set with `setErrors` a moment before. Apply server errors after the form is
rendered (`afterNextRender`) or keep the form in the DOM and hide it.

## 5. Common mistakes

| Mistake | Consequence | Fix |
|---|---|---|
| `parseFloat(amount) * 100` | 0.29 becomes 28.999…; 1,234.56 becomes 1 | `parseMoney` (A01) |
| A new key on every click | A retry books the payment twice | Same body, same key |
| No disabled state while sending | Double POST on double click | Disable + guard in code |
| Async validator on every keystroke | One lookup per key, rate limits | `updateOn: 'blur'` or debounce |
| Server errors shown only as a toast | The user cannot see which field is wrong | Map `errors[].field` to controls |
| Red border only | Invisible to screen readers and colour-blind users | Text, `aria-invalid`, `aria-describedby` |
| Placeholder as label | Disappears when typing, poor accessibility | A visible `<label>` |

## 6. Interview questions

1. **Template-driven or reactive forms for a payment?** Reactive and typed: validators in code, testable, explicit state.
2. **How do you validate an IBAN?** Shape per country, then mod-97; then ask the directory whether it exists; the server validates again.
3. **How do you avoid paying twice?** An Idempotency-Key per attempt reused on retry, a disabled button while sending, and server-side idempotency.
4. **How do you show server validation errors?** Problem details with field errors mapped to controls; the rest in a banner.
5. **What makes a form accessible?** Labels, error text linked with `aria-describedby`, `aria-invalid`, focus management, keyboard use, no colour-only signals.

## 7. Further reading

1. Angular guide, Typed forms: https://angular.dev/guide/forms/typed-forms
2. Angular guide, Form validation (async and cross-field): https://angular.dev/guide/forms/form-validation
3. RFC 9457, Problem Details for HTTP APIs: https://www.rfc-editor.org/rfc/rfc9457
4. IETF draft, The Idempotency-Key HTTP header field: https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header/
5. W3C WAI, Forms tutorial (validation, notifications): https://www.w3.org/WAI/tutorials/forms/
