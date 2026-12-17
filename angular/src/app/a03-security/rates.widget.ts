import { HttpClient } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RATES_URL } from '../core/api';

/** Provided: FX rates from a public third-party API on another origin. It must never receive the user's token. */
@Component({
  selector: 'app-rates-widget',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `@if (rates(); as r) { <p data-testid="rates">1 EUR = {{ r.rates['TND'] }} TND ({{ r.date }})</p> }`,
})
export class RatesWidget {
  readonly rates = toSignal(inject(HttpClient).get<{ date: string; rates: Record<string, number> }>(`${inject(RATES_URL)}/rates`));
}
