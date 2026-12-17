import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/** Lab A04: the live payment tracker (EXERCISE steps 3-5). Skeleton. */
@Component({
  selector: 'app-payment-tracker',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<h1>Payment {{ id() }}</h1><p>TODO(A04)</p>`,
})
export class PaymentTrackerPage {
  readonly id = input.required<string>();
}
