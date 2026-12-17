import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/** Lab A01: one account's transactions, server-side paging and a debounced search (EXERCISE steps 3-5). Skeleton. */
@Component({
  selector: 'app-transactions-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<h1>Transactions</h1><p>TODO(A01) {{ id() }}</p>`,
})
export class TransactionsPage {
  /** The account id from the route (:id), bound by withComponentInputBinding(). */
  readonly id = input.required<string>();
}
