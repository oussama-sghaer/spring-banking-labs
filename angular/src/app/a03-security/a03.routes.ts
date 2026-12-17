import { Routes } from '@angular/router';
import { requireRole, requireSignedIn } from './role.guard';

export const A03_ROUTES: Routes = [
  { path: 'login', loadComponent: () => import('./login.page').then((m) => m.LoginPage), title: 'Sign in' },
  { path: 'forbidden', loadComponent: () => import('./forbidden.page').then((m) => m.ForbiddenPage), title: 'Forbidden' },
  {
    path: 'back-office/accounts/:id',
    canMatch: [requireRole('back-office')],
    loadComponent: () => import('./back-office-account.page').then((m) => m.BackOfficeAccountPage),
    title: 'Back office: account',
  },
  { path: 'back-office/accounts/:id', redirectTo: 'forbidden' },
  {
    path: '',
    pathMatch: 'full',
    canActivate: [requireSignedIn],
    loadComponent: () => import('./security-home.page').then((m) => m.SecurityHomePage),
    title: 'Security',
  },
];
