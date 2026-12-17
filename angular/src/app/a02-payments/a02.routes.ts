import { Routes } from '@angular/router';

export const A02_ROUTES: Routes = [
  { path: 'pay', loadComponent: () => import('./pay.page').then((m) => m.PayPage), title: 'New payment' },
  { path: 'pay/done/:id', loadComponent: () => import('./done.page').then((m) => m.DonePage), title: 'Payment sent' },
];
