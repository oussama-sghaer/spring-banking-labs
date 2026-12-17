import { expect, Page, test } from '@playwright/test';
import { configure, Logged, PASSWORD, requests, resetMock } from '../support';

// Lab A03 checks (provided): sign-in, token handling, refresh, role guards, XSS and CSP.
// Contract in labs/A03-angular-spa-security/EXERCISE.md.

test.beforeEach(async ({ request }) => resetMock(request));

async function signIn(page: Page, username = 'celine', password = PASSWORD) {
  await page.getByLabel(/username/i).fill(username);
  await page.getByLabel(/password/i).fill(password);
  await page.getByTestId('sign-in').click();
}

const storageUsed = (page: Page) => page.evaluate(() => localStorage.length + sessionStorage.length);
const withMethod = (logged: Logged[], method: string) => logged.filter((r) => r.method === method);

test('A03.1 signed-out users are sent to sign in, then back; tokens never reach web storage', async ({ page }) => {
  await page.goto('/a03');
  await expect(page).toHaveURL(/\/a03\/login\?returnUrl=%2Fa03$/);
  await signIn(page, 'celine', 'wrong-password');
  await expect(page.getByTestId('login-error')).toBeVisible();
  await signIn(page);
  await expect(page).toHaveURL(/\/a03$/);
  await expect(page.getByTestId('profile-name')).toHaveText('Celine Schmitt');
  await expect(page.getByTestId('signed-in-as')).toHaveText('Celine Schmitt');
  expect(await storageUsed(page)).toBe(0);
});

test('A03.2 the token goes to the bank API and nowhere else', async ({ page, request }) => {
  await page.goto('/a03/login');
  await signIn(page);
  await expect(page.getByTestId('rates')).toContainText('TND');
  const rates = await requests(request, '/rates');
  expect(rates.length).toBeGreaterThan(0);
  expect(rates.every((r) => r.authorization === null)).toBe(true);
  const me = await requests(request, '/api/v1/me');
  expect(me.at(-1)?.authorization).toMatch(/^Bearer /);
});

test('A03.3 an expired token is refreshed once for concurrent calls, without the user noticing', async ({ page, request }) => {
  await configure(request, { tokenTtlSeconds: 2 });
  await page.goto('/a03/login');
  await signIn(page);
  await expect(page.getByTestId('profile-name')).toHaveText('Celine Schmitt');
  await page.waitForTimeout(3_000);
  const retried = page.waitForResponse((r) => r.url().endsWith('/api/v1/accounts') && r.status() === 200);
  await page.getByTestId('reload').click();
  await retried;
  await expect(page.getByTestId('account-count')).toHaveText('2');
  await expect(page.getByTestId('profile-name')).toHaveText('Celine Schmitt');
  expect(withMethod(await requests(request, '/auth/refresh'), 'POST')).toHaveLength(1);
  await expect(page).toHaveURL(/\/a03$/);
});

test('A03.4 when the refresh fails the user is signed out and asked to sign in again', async ({ page, request }) => {
  await configure(request, { tokenTtlSeconds: 2, refreshFails: true });
  await page.goto('/a03/login');
  await signIn(page);
  await expect(page.getByTestId('profile-name')).toBeVisible();
  await page.waitForTimeout(3_000);
  await page.getByTestId('reload').click();
  await expect(page).toHaveURL(/\/a03\/login\?returnUrl=%2Fa03$/);
  await expect(page.getByTestId('signed-in-as')).toHaveCount(0);
});

test('A03.5 the return URL cannot send the user to another site', async ({ page }) => {
  for (const target of ['https://evil.example/phish', '//evil.example/phish', 'javascript:alert(1)']) {
    await page.goto(`/a03/login?returnUrl=${encodeURIComponent(target)}`);
    await signIn(page);
    await expect(page.getByTestId('signed-in-as')).toBeVisible();
    expect(new URL(page.url()).origin).toBe('http://localhost:4300');
    await page.getByTestId('logout').click();
    await expect(page.getByTestId('signed-in-as')).toHaveCount(0);
  }
});

test('A03.6 back-office pages: signed-out users sign in, customers are refused before any call', async ({ page, request }) => {
  await page.goto('/a03/back-office/accounts/ACC-000003');
  await expect(page).toHaveURL(/\/a03\/login\?returnUrl=%2Fa03%2Fback-office%2Faccounts%2FACC-000003$/);
  await signIn(page);
  await expect(page).toHaveURL(/\/a03\/forbidden$/);
  await expect(page.getByTestId('forbidden')).toBeVisible();
  expect(await requests(request, '/api/v1/back-office')).toHaveLength(0);
});

test('A03.7 hostile remittance text is shown as text and still highlighted', async ({ page }) => {
  await page.goto(`/a03/login?returnUrl=${encodeURIComponent('/a03/back-office/accounts/ACC-000001?q=refund')}`);
  await signIn(page, 'agent');
  await expect(page.getByTestId('bo-owner')).toHaveText('celine');
  await expect(page.getByTestId('bo-iban')).toHaveText('FR76 3000 6000 0112 3456 7890 189');
  const hostile = page.getByTestId('remittance').filter({ hasText: 'onerror' });
  await expect(hostile).toHaveCount(1);
  await expect(hostile).toContainText('<b>now</b>');
  await expect(hostile.locator('mark')).toHaveText(['refund']);
  await expect(page.locator('main img, main b')).toHaveCount(0);
  expect(await page.evaluate(() => (window as unknown as { __xss?: number }).__xss)).toBeUndefined();
});

test('A03.8 logging out ends the session on the server too', async ({ page, request }) => {
  await page.goto('/a03/login');
  await signIn(page);
  await page.getByTestId('logout').click();
  await expect(page).toHaveURL(/\/a03\/login/);
  const logout = withMethod(await requests(request, '/auth/logout'), 'POST');
  expect(logout).toHaveLength(1);
  expect(logout[0].authorization).toMatch(/^Bearer /);
  await page.goto('/a03');
  await expect(page).toHaveURL(/\/a03\/login/);
});

test('A03.9 a strict Content-Security-Policy is sent and the app runs under it', async ({ page }) => {
  const violations: string[] = [];
  page.on('console', (m) => { if (/Content Security Policy/i.test(m.text())) violations.push(m.text()); });
  const response = await page.goto('/a03/login');
  const csp = response?.headers()['content-security-policy'] ?? '';
  const directive = (name: string) => csp.split(';').map((d) => d.trim()).find((d) => d.startsWith(`${name} `)) ?? '';
  expect(directive('default-src')).toContain("'self'");
  expect(directive('script-src')).toBeTruthy();
  expect(directive('script-src')).not.toMatch(/'unsafe-inline'|'unsafe-eval'|\*/);
  expect(directive('object-src')).toBe("object-src 'none'");
  expect(directive('base-uri')).toContain("'self'");
  expect(directive('frame-ancestors')).toBe("frame-ancestors 'none'");
  expect(directive('connect-src')).not.toContain('*');
  await signIn(page);
  await expect(page.getByTestId('rates')).toBeVisible();
  expect(violations).toEqual([]);
});
