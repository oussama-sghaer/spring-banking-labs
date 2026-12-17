import { FormControl } from '@angular/forms';
import { firstValueFrom, isObservable, of } from 'rxjs';
import { amountValidator, beneficiaryValidator, formatIban, ibanValidator } from './validators';

// Lab A02, provided.
describe('A02 validators', () => {
  const check = (value: string) => ibanValidator(new FormControl(value));

  it('accepts valid IBANs in any spacing and case', () => {
    for (const iban of ['DE89 3704 0044 0532 0130 00', 'de89370400440532013000', 'GB82WEST12345698765432', 'TN5910006035183598478831']) {
      expect(check(iban), iban).toBeNull();
    }
    expect(check('')).toBeNull();
  });

  it('rejects IBANs with a wrong checksum or shape', () => {
    for (const iban of ['DE89370400440532013001', 'XX', 'DE89-3704-0044', '1234567890123456']) {
      expect(check(iban), iban).toEqual({ iban: true });
    }
  });

  it('checks the amount against the currency and the balance', () => {
    const validator = amountValidator('EUR', () => 10_000);
    expect(validator(new FormControl(''))).toBeNull();
    expect(validator(new FormControl('99.99'))).toBeNull();
    expect(validator(new FormControl('100.00'))).toBeNull();
    expect(validator(new FormControl('100.01'))).toEqual({ amount: 'insufficient' });
    expect(validator(new FormControl('12.345'))).toEqual({ amount: 'invalid' });
    expect(validator(new FormControl('-3'))).toEqual({ amount: 'invalid' });
    expect(amountValidator('EUR', () => null)(new FormControl('1000000'))).toBeNull();
  });

  it('asks the directory for the beneficiary, only for valid IBANs', async () => {
    const asked: string[] = [];
    const lookup = (iban: string) => { asked.push(iban); return of(iban.startsWith('GB') ? 'Amelia Clarke' : null); };
    const run = async (value: string) => {
      const result = beneficiaryValidator(lookup)(new FormControl(value));
      return isObservable(result) ? firstValueFrom(result) : result;
    };
    expect(await run('GB82 WEST 1234 5698 7654 32')).toBeNull();
    expect(await run('NL91ABNA0417164300')).toEqual({ unknownBeneficiary: true });
    expect(await run('XX12')).toBeNull();
    expect(asked).toEqual(['GB82WEST12345698765432', 'NL91ABNA0417164300']);
  });

  it('formats an IBAN in groups of four', () => {
    expect(formatIban('GB82WEST12345698765432')).toBe('GB82 WEST 1234 5698 7654 32');
    expect(formatIban('de89 3704 0044 0532 0130 00')).toBe('DE89 3704 0044 0532 0130 00');
  });
});
