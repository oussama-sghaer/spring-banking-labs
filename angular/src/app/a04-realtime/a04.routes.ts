import { Routes } from '@angular/router';

export const A04_ROUTES: Routes = [
  { path: 'payments/:id', loadComponent: () => import('./payment-tracker.page').then((m) => m.PaymentTrackerPage), title: 'Payment' },
];
