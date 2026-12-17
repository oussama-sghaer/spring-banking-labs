import { Routes } from '@angular/router';

export const A01_ROUTES: Routes = [
  { path: 'accounts', loadComponent: () => import('./accounts.page').then((m) => m.AccountsPage), title: 'Accounts' },
  {
    path: 'accounts/:id',
    loadComponent: () => import('./transactions.page').then((m) => m.TransactionsPage),
    title: 'Transactions',
  },
];
