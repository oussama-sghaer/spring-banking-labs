import { expect, Page, test } from '@playwright/test';
import { API, configure, Logged, requests, resetMock } from '../support';

// Lab A02 checks (provided): a payment form that validates like a bank, explains errors accessibly and never
// double-pays. Contract in labs/A02-angular-payment-forms/EXERCISE.md.

const KNOWN = 'GB82 WEST 1234 5698 7654 32'; // Amelia Clarke in the mock directory
const UNKNOWN = 'NL91ABNA0417164300';           // valid checksum, not in the directory

test.beforeEach(async ({ request }) => resetMock(request));

async function fill(page: Page, values: { iban?: string; amount?: string; reference?: string }) {
  await page.goto('/a02/pay');
  await expect(page.getByLabel(/from account/i)).toBeVisible();
  if (values.iban !== undefined) await page.getByLabel(/iban/i).fill(values.iban);
  if (values.iban !== undefined) await page.getByLabel(/iban/i).blur();
  if (values.amount !== undefined) await page.getByLabel(/amount/i).fill(values.amount);
  if (values.reference !== undefined) await page.getByLabel(/reference/i).fill(values.reference);
}

const posts = async (request: Parameters<typeof requests>[0]) =>
  (await requests(request, '/api/v1/payments')).filter((r: Logged) => r.method === 'POST' && r.path === '/api/v1/payments');

test('A02.1 an invalid IBAN is explained next to the field, accessibly', async ({ page }) => {
  await fill(page, { iban: 'DE89 3704 0044 0532 0130 01' });
  const iban = page.getByLabel(/iban/i);
  await expect(page.getByTestId('iban-error')).toContainText(/not valid/i);
  await expect(iban).toHaveAttribute('aria-invalid', 'true');
  const describedBy = (await iban.getAttribute('aria-describedby')) ?? '';
  expect(describedBy.split(/\s+/)).toContain(await page.getByTestId('iban-error').getAttribute('id'));
});

test('A02.2 reviewing an incomplete form focuses the first invalid field and sends nothing', async ({ page, request }) => {
  await fill(page, {});
  await page.getByTestId('review').click();
  await expect(page.getByLabel(/iban/i)).toBeFocused();
  await expect(page.getByTestId('amount-error')).toBeVisible();
  await expect(page.getByTestId('review-summary')).toHaveCount(0);
  expect(await posts(request)).toHaveLength(0);
});

test('A02.3 amounts are checked for decimals and against the balance', async ({ page }) => {
  await fill(page, { iban: KNOWN, amount: '12.345' });
  await page.getByLabel(/amount/i).blur();
  await expect(page.getByTestId('amount-error')).toContainText(/valid amount/i);
  await page.getByLabel(/amount/i).fill('99999999.00');
  await page.getByLabel(/amount/i).blur();
  await expect(page.getByTestId('amount-error')).toContainText(/balance/i);
});

test('A02.4 the beneficiary is looked up: unknown is an error, known fills the name', async ({ page }) => {
  await fill(page, { iban: UNKNOWN });
  await expect(page.getByTestId('iban-error')).toContainText(/not found|unknown/i);
  await page.getByLabel(/iban/i).fill(KNOWN);
  await page.getByLabel(/iban/i).blur();
  await expect(page.getByLabel(/beneficiary name/i)).toHaveValue('Amelia Clarke');
  await expect(page.getByTestId('iban-error')).toHaveCount(0);
});

test('A02.5 paying your own account is refused before the bank sees it', async ({ page }) => {
  await fill(page, { iban: 'FR76 3000 6000 0112 3456 7890 189' });  // ACC-000001, the default "from" account
  await expect(page.getByTestId('iban-error')).toContainText(/own account|account you pay from/i);
});

test('A02.6 review then confirm sends one exact payment', async ({ page, request }) => {
  await fill(page, { iban: KNOWN, amount: '12.34', reference: 'Invoice 2026-118' });
  await expect(page.getByLabel(/beneficiary name/i)).toHaveValue('Amelia Clarke');
  await page.getByTestId('review').click();
  const summary = page.getByTestId('review-summary');
  await expect(summary).toContainText('€12.34');
  await expect(summary).toContainText('Amelia Clarke');
  await expect(summary).toContainText('GB82 WEST 1234 5698 7654 32');
  await page.getByTestId('confirm').dblclick();
  await expect(page).toHaveURL(/\/a02\/pay\/done\/PAY-/);
  await expect(page.getByTestId('payment-id')).toHaveText(/^PAY-[0-9A-F]{8}$/);
  const sent = await posts(request);
  expect(sent).toHaveLength(1);
  expect(sent[0].idempotencyKey).toMatch(/^[0-9a-f-]{36}$/);
  expect(sent[0].body).toMatchObject({ debitAccountId: 'ACC-000001', creditorIban: 'GB82WEST12345698765432',
    creditorName: 'Amelia Clarke', amountMinor: 1234, currency: 'EUR', reference: 'Invoice 2026-118' });
});

test('A02.7 a failed send can be retried and is booked once', async ({ page, request }) => {
  await configure(request, { failNextPayments: 1 });
  await fill(page, { iban: KNOWN, amount: '20.00', reference: 'Retry test' });
  await expect(page.getByLabel(/beneficiary name/i)).toHaveValue('Amelia Clarke');
  await page.getByTestId('review').click();
  await page.getByTestId('confirm').click();
  await expect(page.getByTestId('form-error')).toContainText(/try again/i);
  await page.getByTestId('retry').click();
  await expect(page).toHaveURL(/\/a02\/pay\/done\/PAY-/);
  const sent = await posts(request);
  expect(sent).toHaveLength(2);
  expect(sent[1].idempotencyKey).toBe(sent[0].idempotencyKey);
  expect((await (await request.get(`${API}/__mock/state`)).json()).payments).toBe(1);
});

test('A02.8 a server rejection lands on its field, and a changed payment gets a new key', async ({ page, request }) => {
  await fill(page, { iban: KNOWN, amount: '15.00', reference: 'BLOCKED goods' });
  await expect(page.getByLabel(/beneficiary name/i)).toHaveValue('Amelia Clarke');
  await page.getByTestId('review').click();
  await page.getByTestId('confirm').click();
  await expect(page.getByTestId('reference-error')).toContainText(/screening/i);
  await page.getByLabel(/reference/i).fill('Garden tools');
  await expect(page.getByTestId('reference-error')).toHaveCount(0);
  await page.getByTestId('review').click();
  await page.getByTestId('confirm').click();
  await expect(page).toHaveURL(/\/a02\/pay\/done\/PAY-/);
  const sent = await posts(request);
  expect(sent).toHaveLength(2);
  expect(sent[1].idempotencyKey).not.toBe(sent[0].idempotencyKey);
});
