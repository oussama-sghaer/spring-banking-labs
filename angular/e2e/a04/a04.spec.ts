import { APIRequestContext, expect, Page, test } from '@playwright/test';
import { API, configure, Logged, requests, resetMock, token } from '../support';

// Lab A04 checks (provided): live status over SSE with tickets, reconnect with backoff and Last-Event-ID,
// optimistic cancel with rollback, and no stream left open. Contract in labs/A04-angular-realtime-state/EXERCISE.md.

test.beforeEach(async ({ request }) => resetMock(request));

async function createPayment(request: APIRequestContext, reference = 'Invoice 2026-140'): Promise<string> {
  const response = await request.post(`${API}/api/v1/payments`, {
    headers: { Authorization: `Bearer ${await token(request)}`, 'Idempotency-Key': crypto.randomUUID() },
    data: { debitAccountId: 'ACC-000001', creditorIban: 'GB82WEST12345698765432', creditorName: 'Amelia Clarke',
      amountMinor: 1000, currency: 'EUR', reference },
  });
  expect(response.status()).toBe(201);
  return (await response.json()).id;
}

const openStreams = async (request: APIRequestContext) => (await (await request.get(`${API}/__mock/state`)).json()).openStreams;
const streamCalls = (logged: Logged[]) => logged.filter((r) => r.method === 'GET' && r.path.endsWith('/events'));
const eventsOf = (page: Page) => page.getByTestId('event').allInnerTexts();

test('A04.1 the status updates live over a ticketed stream, then the stream closes', async ({ page, request }) => {
  const id = await createPayment(request);
  await page.goto(`/a04/payments/${id}`);
  await expect(page.getByTestId('status')).toHaveText('PENDING');
  await expect(page.getByTestId('connection')).toHaveText('live');
  await expect(page.getByTestId('status')).toHaveText('BOOKED', { timeout: 5_000 });
  await expect(page.getByTestId('status')).toHaveText('COMPLETED', { timeout: 5_000 });
  expect((await eventsOf(page)).map((t) => t.match(/[A-Z]{6,}/)?.[0])).toEqual(['PENDING', 'BOOKED', 'COMPLETED']);
  const logged = await requests(request, '/api/v1');
  const streams = streamCalls(logged);
  expect(streams.length).toBeGreaterThan(0);
  expect(streams[0].query.ticket).toBeTruthy();
  expect(JSON.stringify(streams[0].query)).not.toMatch(/eyJ|access_token|Bearer/);
  expect(logged.filter((r) => r.method === 'POST' && r.path === '/api/v1/stream-tickets').length).toBe(streams.length);
  await expect(page.getByTestId('connection')).toHaveText('closed');
  await expect.poll(() => openStreams(request)).toBe(0);
});

test('A04.2 a dropped stream reconnects with growing delays and a new ticket, resumes and shows no duplicates', async ({ page, request }) => {
  await configure(request, { statusDelayMs: 2_500 });
  const id = await createPayment(request);
  await page.goto(`/a04/payments/${id}`);
  await expect(page.getByTestId('connection')).toHaveText('live');
  await configure(request, { dropStreamAfterEvents: 1, failNextTickets: 3 });
  await expect(page.getByTestId('connection')).toHaveText('reconnecting', { timeout: 5_000 });
  await expect(page.getByTestId('status')).toHaveText('COMPLETED', { timeout: 15_000 });
  expect((await eventsOf(page)).map((t) => t.match(/[A-Z]{6,}/)?.[0])).toEqual(['PENDING', 'BOOKED', 'COMPLETED']);
  const logged = await requests(request, '/api/v1');
  const tickets = logged.filter((r) => r.method === 'POST' && r.path === '/api/v1/stream-tickets').map((r) => r.at);
  expect(tickets.length).toBeGreaterThanOrEqual(5);
  expect(tickets[2] - tickets[1]).toBeGreaterThanOrEqual(450);
  expect(tickets[3] - tickets[2]).toBeGreaterThanOrEqual(900);
  const streams = streamCalls(logged);
  expect(streams.length).toBeGreaterThanOrEqual(2);
  expect(new Set(streams.map((s) => s.query.ticket)).size).toBe(streams.length);
  expect(Number(streams[1].lastEventId ?? streams[1].query.lastEventId ?? 0)).toBeGreaterThanOrEqual(1);
});

test('A04.3 cancel shows at once and is confirmed by the bank', async ({ page, request }) => {
  await configure(request, { statusDelayMs: 8_000, cancelDelayMs: 1_500 });
  const id = await createPayment(request);
  await page.goto(`/a04/payments/${id}`);
  await expect(page.getByTestId('connection')).toHaveText('live');
  await page.getByTestId('cancel').click();
  await expect(page.getByTestId('status')).toHaveText('CANCELLED', { timeout: 500 });
  await expect(page.getByTestId('cancel')).toHaveCount(0);
  await expect.poll(async () => (await eventsOf(page)).at(-1), { timeout: 5_000 }).toContain('CANCELLED');
  await expect(page.getByTestId('cancel-error')).toHaveCount(0);
});

test('A04.4 a refused cancel rolls back to the real status and says why', async ({ page, request }) => {
  await configure(request, { statusDelayMs: 1_500, cancelDelayMs: 2_500 });
  const id = await createPayment(request);
  await page.goto(`/a04/payments/${id}`);
  await expect(page.getByTestId('connection')).toHaveText('live');
  await page.getByTestId('cancel').click();
  await expect(page.getByTestId('status')).toHaveText('CANCELLED', { timeout: 500 });
  await expect(page.getByTestId('cancel-error')).toContainText(/already/i, { timeout: 5_000 });
  await expect(page.getByTestId('status')).toHaveText(/BOOKED|COMPLETED/);
  await expect(page.getByTestId('status')).toHaveText('COMPLETED', { timeout: 5_000 });
});

test('A04.5 leaving the page closes the stream', async ({ page, request }) => {
  await configure(request, { statusDelayMs: 30_000 });
  const id = await createPayment(request);
  await page.goto(`/a04/payments/${id}`);
  await expect(page.getByTestId('connection')).toHaveText('live');
  expect(await openStreams(request)).toBe(1);
  await page.getByRole('link', { name: 'Banking UI labs' }).click();
  await expect.poll(() => openStreams(request)).toBe(0);
});
