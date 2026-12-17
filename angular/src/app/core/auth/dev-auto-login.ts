import { inject } from '@angular/core';
import { CanActivateFn } from '@angular/router';
import { AuthService } from './auth.service';

/**
 * Lab convenience for A01, A02 and A04: signs in as the mock customer "celine" so those pages have data before you
 * reach A03 (login, guards). Dummy local password of the mock API. Never ship something like this.
 */
export const devAutoLogin: CanActivateFn = async () => {
  const auth = inject(AuthService);
  if (!auth.signedIn()) {
    await auth.login('celine', 'lab-password');
  }
  return true;
};
