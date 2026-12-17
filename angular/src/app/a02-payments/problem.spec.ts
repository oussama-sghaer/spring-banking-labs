import { FormControl, FormGroup } from '@angular/forms';
import { applyProblem } from './problem';

// Lab A02, provided.
describe('A02 applyProblem', () => {
  const fields = { creditorIban: 'iban', amountMinor: 'amount', reference: 'reference' };
  const form = () => new FormGroup({ iban: new FormControl('x'), amount: new FormControl('1'), reference: new FormControl('') });

  it('puts field errors of a 422 on their controls', () => {
    const f = form();
    const message = applyProblem({ title: 'Validation failed', status: 422, detail: 'Some fields are not valid',
      errors: [{ field: 'reference', code: 'SCREENING', message: 'Rejected by screening' }] }, f, fields);
    expect(message).toBeNull();
    expect(f.controls.reference.errors).toEqual({ server: 'Rejected by screening' });
    expect(f.controls.reference.touched).toBe(true);
    expect(f.controls.iban.errors).toBeNull();
  });

  it('returns a message for errors that belong to no field', () => {
    const f = form();
    expect(applyProblem({ title: 'Validation failed', status: 422, detail: 'Some fields are not valid',
      errors: [{ field: 'currency', code: 'UNSUPPORTED_CURRENCY', message: 'Only EUR' }] }, f, fields)).toBe('Only EUR');
    expect(applyProblem({ title: 'Service unavailable', status: 503, detail: 'Please try again' }, f, fields))
      .toBe('Please try again');
    expect(applyProblem({ title: 'Conflict', status: 409 }, f, fields)).toBe('Conflict');
  });
});
