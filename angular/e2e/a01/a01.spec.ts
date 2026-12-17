import { expect, test } from '@playwright/test';
import { API, configure, eur, requests, resetMock, token } from '../support';

// Lab A01 checks (provided): accounts, server-side paging, debounced search with cancellation, UI states.
// The data-testid contract is in labs/A01-angular-foundations/EXERCISE.md.

const TX = '/api/v1/accounts/ACC-000001/transactions';

test.beforeEach(async ({ request }) => resetMock(request));

test('A01.1 accounts show each balance formatted from minor units', async ({ page, request }) => {
  const accounts = await (await request.get(`${API}/api/v1/accounts`, {
    headers: { Authorization: `Bearer ${await token(request)}` } })).json();
  await page.goto('/a01/accounts');
  await expect(page.getByTestId('account')).toHaveCount(2);
  for (const account of accounts) {
    const row = page.getByTestId('account').filter({ hasText: account.name });
    await expect(row.getByTestId('account-balance')).toHaveText(eur(account.balanceMinor));
  }
  await page.getByTestId('account').filter({ hasText: 'Current account' }).getByRole('link').click();
  await expect(page).toHaveURL(/\/a01\/accounts\/ACC-000001$/);
});

test('A01.2 the first page shows 20 transactions, the total and the page count', async ({ page }) => {
  await page.goto('/a01/accounts/ACC-000001');
  await expect(page.getByTestId('tx-row')).toHaveCount(20);
  await expect(page.getByTestId('total')).toContainText('237');
  await expect(page.getByTestId('page-info')).toHaveText(/Page 1 of 12/);
  await expect(page.getByTestId('prev')).toBeDisabled();
  await expect(page.getByTestId('tx-row').first().getByTestId('tx-amount')).toHaveText(/^-?€[\d,]+\.\d{2}$/);
});

test('A01.3 paging asks the server for the next page', async ({ page, request }) => {
  await page.goto('/a01/accounts/ACC-000001');
  await expect(page.getByTestId('tx-row')).toHaveCount(20);
  await page.getByTestId('next').click();
  await expect(page.getByTestId('page-info')).toHaveText(/Page 2 of 12/);
  const pages = (await requests(request, TX)).map((r) => r.query['page']);
  expect(pages).toContain('1');
  await page.getByTestId('prev').click();
  await expect(page.getByTestId('page-info')).toHaveText(/Page 1 of 12/);
});

test('A01.4 typing a search sends one request after a pause, from page 1', async ({ page, request }) => {
  await page.goto('/a01/accounts/ACC-000001');
  await expect(page.getByTestId('tx-row')).toHaveCount(20);
  await page.getByTestId('next').click();
  await expect(page.getByTestId('page-info')).toHaveText(/Page 2/);
  await page.getByTestId('search').pressSequentially('rent', { delay: 40 });
  await expect(page.getByTestId('total')).toContainText('18');
  await page.waitForTimeout(800);
  const searches = (await requests(request, TX)).filter((r) => r.query['q']);
  expect(searches.map((r) => r.query['q'])).toEqual(['rent']);
  expect(searches[0].query['page'] ?? '0').toBe('0');
  for (const text of await page.getByTestId('tx-row').allTextContents()) expect(text).toMatch(/rent/i);
});

test('A01.5 a slow earlier search never overwrites a newer one', async ({ page, request }) => {
  await page.goto('/a01/accounts/ACC-000001');
  await expect(page.getByTestId('tx-row')).toHaveCount(20);
  await configure(request, { slowQuery: 'r', slowMs: 1500 });
  await page.getByTestId('search').fill('r');
  await page.waitForTimeout(600);                                  // "r" is now in flight (slow)
  await page.getByTestId('search').fill('rent');
  await page.waitForTimeout(2500);                                 // the slow "r" answer has arrived by now
  await expect(page.getByTestId('total')).toContainText('18');
  for (const text of await page.getByTestId('tx-row').allTextContents()) expect(text).toMatch(/rent/i);
});

test('A01.6 errors and empty results have their own states', async ({ page, request }) => {
  await configure(request, { failNextTransactions: 1 });
  await page.goto('/a01/accounts/ACC-000001');
  await expect(page.getByTestId('error')).toBeVisible();
  await expect(page.getByTestId('tx-row')).toHaveCount(0);
  await page.getByTestId('retry').click();
  await expect(page.getByTestId('tx-row')).toHaveCount(20);
  await expect(page.getByTestId('error')).toHaveCount(0);
  await page.getByTestId('search').fill('zzzz');
  await expect(page.getByTestId('empty')).toBeVisible();
  await expect(page.getByTestId('tx-row')).toHaveCount(0);
});

test('A01.7 a slow page shows a loading state', async ({ page, request }) => {
  await configure(request, { latencyMs: 1200 });
  await page.goto('/a01/accounts/ACC-000001');
  await expect(page.getByTestId('loading')).toBeVisible();
  await expect(page.getByTestId('tx-row')).toHaveCount(20, { timeout: 15_000 });
  await expect(page.getByTestId('loading')).toHaveCount(0);
});
