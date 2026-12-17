// Lab A02: validators for the payment form. Yours to implement (EXERCISE step 1); specs in validators.spec.ts.
import { AsyncValidatorFn, ValidatorFn } from '@angular/forms';
import { Observable } from 'rxjs';

/** Valid IBAN (ISO 13616, mod-97), spaces and lower case allowed. Empty -> no error (use Validators.required). */
export const ibanValidator: ValidatorFn = () => {
  throw new Error('TODO(A02): ibanValidator');
};

/**
 * Typed amount (parsed with A01's parseMoney): { amount: 'invalid' } when it is not a valid positive amount with the
 * currency's decimals, { amount: 'insufficient' } when above balance() (when balance() is not null). Empty -> null.
 */
export function amountValidator(currency: string, balance: () => number | null, locale = 'en-US'): ValidatorFn {
  throw new Error(`TODO(A02): amountValidator(${currency}, ${balance}, ${locale})`);
}

/**
 * Asks the bank's directory whether the beneficiary exists: lookup(iban) emits the holder's name or null.
 * { unknownBeneficiary: true } when null; no lookup (null) when the IBAN itself is invalid or empty.
 */
export function beneficiaryValidator(lookup: (iban: string) => Observable<string | null>): AsyncValidatorFn {
  throw new Error(`TODO(A02): beneficiaryValidator(${lookup})`);
}

/** "GB82WEST12345698765432" -> "GB82 WEST 1234 5698 7654 32" (display only). */
export function formatIban(iban: string): string {
  throw new Error(`TODO(A02): formatIban(${iban})`);
}
