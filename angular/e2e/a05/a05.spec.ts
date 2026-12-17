import AxeBuilder from '@axe-core/playwright';
import { APIRequestContext, expect, Page, test } from '@playwright/test';
import { API, PASSWORD, resetMock, token } from '../support';

// Lab A05 browser checks (provided): accessibility of every lab page, keyboard-only payment, skip link, focus.
// Contract in labs/A05-angular-quality/EXERCISE.md.

test.beforeEach(async ({ request }) => resetMock(request, { statusDelayMs: 30_000 }));

async function createPayment(request: APIRequestContext): Promise<string> {
  const response = await request.post(`${API}/api/v1/payments`, {
    headers: { Authorization: `Bearer ${await token(request)}`, 'Idempotency-Key': crypto.randomUUID() },
    data: { debitAccountId: 'ACC-000001', creditorIban: 'GB82WEST12345698765432', creditorName: 'Amelia Clarke',
      amountMinor: 1000, currency: 'EUR', reference: 'A05' },
  });
  return (await response.json()).id;
}

async function expectAccessible(page: Page, name: string) {
  const { violations } = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  const serious = violations.filter((v) => v.impact === 'serious' || v.impact === 'critical')
    .map((v) => `${v.id}: ${v.nodes.map((n) => n.target.join(' ')).slice(0, 3).join(' | ')}`);
  expect(serious, `${name} has serious accessibility violations`).toEqual([]);
}

test('A05.1 every lab page passes axe (WCAG 2.2 AA, no serious or critical violation)', async ({ page, request }) => {
  const id = await createPayment(request);
  const pages: [string, string][] = [
    ['/a01/accounts', 'account'], ['/a01/accounts/ACC-000001', 'tx-row'], ['/a02/pay', 'review'],
    ['/a04/payments/' + id, 'status'], ['/a03/login', 'sign-in'],
  ];
  for (const [url, testId] of pages) {
    await page.goto(url);
    await expect(page.getByTestId(testId).first()).toBeVisible();
    await expectAccessible(page, url);
  }
  await page.goto('/a02/pay');
  await page.getByTestId('review').click();
  await expect(page.getByTestId('amount-error')).toBeVisible();
  await expectAccessible(page, '/a02/pay with errors');
  await page.goto(`/a03/login?returnUrl=${encodeURIComponent('/a03/back-office/accounts/ACC-000001?q=refund')}`);
  await page.getByLabel(/username/i).fill('agent');
  await page.getByLabel(/password/i).fill(PASSWORD);
  await page.getByTestId('sign-in').click();
  await expect(page.getByTestId('bo-owner')).toBeVisible();
  await expectAccessible(page, '/a03/back-office/accounts/ACC-000001');
});

test('A05.2 the skip link is the first stop and moves focus to the main content', async ({ page }) => {
  await page.goto('/a01/accounts');
  await expect(page.getByTestId('account').first()).toBeVisible();
  await page.keyboard.press('Tab');
  const skip = page.getByRole('link', { name: /skip to main content/i });
  await expect(skip).toBeFocused();
  await expect(skip).toBeVisible();
  await page.keyboard.press('Enter');
  await expect(page.locator('main')).toBeFocused();
});

test('A05.3 a payment can be made with the keyboard only, with a visible focus at every step', async ({ page }) => {
  await page.goto('/a02/pay');
  await expect(page.getByLabel(/from account/i)).toBeVisible();
  const outlines: string[] = [];
  const typeInto = async (label: RegExp, text: string) => {
    for (let i = 0; i < 25 && !(await page.getByLabel(label).evaluate((el) => el === document.activeElement)); i++) {
      await page.keyboard.press('Tab');
      outlines.push(await page.evaluate(() => {
        const s = getComputedStyle(document.activeElement as Element);
        return s.outlineStyle !== 'none' && parseFloat(s.outlineWidth) >= 2 ? 'ok' : `${document.activeElement?.outerHTML.slice(0, 60)}`;
      }));
    }
    await expect(page.getByLabel(label)).toBeFocused();
    await page.keyboard.type(text);
  };
  await typeInto(/iban/i, 'GB82 WEST 1234 5698 7654 32');
  await typeInto(/amount/i, '25.00');
  await expect(page.getByLabel(/beneficiary name/i)).toHaveValue('Amelia Clarke');
  await typeInto(/reference/i, 'Keyboard only');
  await page.keyboard.press('Enter');
  await expect(page.getByTestId('confirm')).toBeVisible();
  for (let i = 0; i < 10 && !(await page.getByTestId('confirm').evaluate((el) => el === document.activeElement)); i++) {
    await page.keyboard.press('Tab');
  }
  await expect(page.getByTestId('confirm')).toBeFocused();
  await page.keyboard.press('Enter');
  await expect(page).toHaveURL(/\/a02\/pay\/done\/PAY-/);
  expect(outlines.filter((o) => o !== 'ok'), 'elements without a visible focus indicator').toEqual([]);
});

test('A05.4 status changes and errors are announced to screen readers', async ({ page, request }) => {
  const id = await createPayment(request);
  await page.goto(`/a04/payments/${id}`);
  await expect(page.getByTestId('status')).toHaveText('PENDING');
  const live = page.locator('[aria-live="polite"], [role="status"]').filter({ has: page.getByTestId('status') })
    .or(page.locator('[data-testid="status"][aria-live="polite"], [data-testid="status"][role="status"]'));
  await expect(live.first()).toBeAttached();
  await page.goto('/a02/pay');
  await page.getByTestId('review').click();
  await expect(page.locator('[role="alert"], [aria-live="assertive"]').first()).toBeAttached();
});
