// Lab A03: route guards. Yours to implement (EXERCISE step 3). The skeleton lets everyone in.
import { CanActivateFn, CanMatchFn } from '@angular/router';

/** Signed-in users only; others go to /a03/login?returnUrl=<the URL they asked for>. */
export const requireSignedIn: CanActivateFn = () => true; // TODO(A03)

/** Users with `role` only; signed-in users without it go to /a03/forbidden (the lazy chunk is not even loaded). */
export function requireRole(role: string): CanMatchFn {
  return () => role.length > 0; // TODO(A03)
}
