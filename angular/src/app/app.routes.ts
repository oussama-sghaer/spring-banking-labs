import { Routes } from '@angular/router';
import { devAutoLogin } from './core/auth/dev-auto-login';

// One lazy route group per lab. Provided; lab A03 adds guards, A05 checks that each group is its own chunk.
export const routes: Routes = [
  { path: '', loadComponent: () => import('./home').then((m) => m.Home), title: 'Banking UI labs' },
  {
    path: 'a01',
    canActivate: [devAutoLogin],
    loadChildren: () => import('./a01-foundations/a01.routes').then((m) => m.A01_ROUTES),
  },
  {
    path: 'a02',
    canActivate: [devAutoLogin],
    loadChildren: () => import('./a02-payments/a02.routes').then((m) => m.A02_ROUTES),
  },
  { path: 'a03', loadChildren: () => import('./a03-security/a03.routes').then((m) => m.A03_ROUTES) },
  {
    path: 'a04',
    canActivate: [devAutoLogin],
    loadChildren: () => import('./a04-realtime/a04.routes').then((m) => m.A04_ROUTES),
  },
  { path: '**', redirectTo: '' },
];
