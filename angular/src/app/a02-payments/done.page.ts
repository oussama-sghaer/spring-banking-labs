import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/** Lab A02: confirmation after a payment was accepted. Skeleton. */
@Component({
  selector: 'app-done-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<h1>Payment sent</h1><p>TODO(A02) {{ id() }}</p>`,
})
export class DonePage {
  readonly id = input.required<string>();
}
