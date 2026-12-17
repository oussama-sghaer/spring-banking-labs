// Lab A02: RFC 9457 problem details to form errors. Yours to implement; specs in problem.spec.ts.
import { FormGroup } from '@angular/forms';
import { Problem } from '../core/models';

/**
 * Puts each field error of a 422 problem on its control as { server: message } (and marks it touched); `fields` maps
 * API field names to control names. Returns the message to show above the form, or null when every error was
 * placed on a field (problem.detail or problem.title for other statuses).
 */
export function applyProblem(problem: Problem, form: FormGroup, fields: Record<string, string>): string | null {
  throw new Error(`TODO(A02): applyProblem(${problem.status}, ${Object.keys(form.controls)}, ${Object.keys(fields)})`);
}
