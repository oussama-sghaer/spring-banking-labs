// API shapes of the mock bank API (mock-api/). Amounts are integers in minor units (cents). Provided.

export interface Account {
  id: string;
  iban: string;
  name: string;
  currency: string;
  balanceMinor: number;
}

export interface Transaction {
  id: string;
  bookedAt: string;
  amountMinor: number; // negative = money out
  currency: string;
  counterparty: string;
  remittanceInfo: string; // free text from the payer: untrusted
}

export interface Page<T> {
  total: number;
  page: number;
  size: number;
  items: T[];
}

export type PaymentStatus = 'PENDING' | 'BOOKED' | 'COMPLETED' | 'REJECTED' | 'CANCELLED';

export interface PaymentEvent {
  seq: number;
  status: PaymentStatus;
  at: string;
}

export interface PaymentRequest {
  debitAccountId: string;
  creditorIban: string;
  creditorName: string;
  amountMinor: number;
  currency: string;
  reference: string;
}

export interface Payment extends PaymentRequest {
  id: string;
  createdAt: string;
  status: PaymentStatus;
  events: PaymentEvent[];
}

/** RFC 9457 problem details; `errors` lists field errors on 422. */
export interface Problem {
  type?: string;
  title: string;
  status: number;
  detail?: string;
  errors?: { field: string; code: string; message: string }[];
}

export interface UserInfo {
  username: string;
  name: string;
  roles: string[];
}
