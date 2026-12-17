import { APIRequestContext, expect } from '@playwright/test';

// Helpers for the lab checks: the mock API's test hooks (mock-api/server.mjs). Provided.
export const API = 'http://localhost:3000';
export const RATES = 'http://localhost:3001';
export const PASSWORD = 'lab-password'; // dummy local password of the mock API

export interface Logged {
  port: number;
  method: string;
  path: string;
  query: Record<string, string>;
  authorization: string | null;
  idempotencyKey: string | null;
  lastEventId: string | null;
  body: unknown;
  at: number;
}

export async function resetMock(request: APIRequestContext, config: Record<string, unknown> = {}) {
  expect((await request.post(`${API}/__mock/reset`)).ok()).toBeTruthy();
  if (Object.keys(config).length) await configure(request, config);
}

export async function configure(request: APIRequestContext, config: Record<string, unknown>) {
  expect((await request.post(`${API}/__mock/config`, { data: config })).ok()).toBeTruthy();
}

export async function requests(request: APIRequestContext, path = ''): Promise<Logged[]> {
  return (await request.get(`${API}/__mock/requests?path=${encodeURIComponent(path)}`)).json();
}

export async function token(request: APIRequestContext, username = 'celine'): Promise<string> {
  const response = await request.post(`${API}/auth/token`, { data: { username, password: PASSWORD } });
  return (await response.json()).access_token;
}

export function eur(amountMinor: number, locale = 'en-US'): string {
  return new Intl.NumberFormat(locale, { style: 'currency', currency: 'EUR' }).format(amountMinor / 100);
}
