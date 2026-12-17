// Lab A01: money in minor units. Yours to implement (EXERCISE step 1); the specs in money.spec.ts are provided.

/** Number of minor-unit digits of a currency, from Intl (EUR 2, TND 3, JPY 0). */
export function minorUnits(currency: string): number {
  throw new Error(`TODO(A01): minorUnits(${currency})`);
}

/** 123456 EUR in en-US -> "€1,234.56". Never divide with floating-point surprises: format the exact value. */
export function formatMoney(amountMinor: number, currency: string, locale = 'en-US'): string {
  throw new Error(`TODO(A01): formatMoney(${amountMinor}, ${currency}, ${locale})`);
}

/**
 * Parses what a person typed into minor units: "1,234.56" (en-US) or "1 234,56" (fr-FR) -> 123456.
 * Returns null for anything that is not a positive amount with at most the currency's minor digits.
 */
export function parseMoney(text: string, currency: string, locale = 'en-US'): number | null {
  throw new Error(`TODO(A01): parseMoney(${text}, ${currency}, ${locale})`);
}
