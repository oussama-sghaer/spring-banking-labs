// Mock bank API for the Angular labs A01-A05. Zero dependencies: `node mock-api/server.mjs`.
// Port 3000: the bank API (CORS for http://localhost:4300). Port 3001: a public third-party API (FX rates).
// /__mock/*: test hooks (request log, config, reset). Never expose a mock like this outside localhost.
import http from 'node:http';
import { randomUUID } from 'node:crypto';
import { ACCOUNTS, BENEFICIARIES, TRANSACTIONS, balanceOf } from './data.mjs';
import { authenticate, login, refresh, resetAuth, revokeAll } from './auth.mjs';
import { cancelPayment, createPayment, onEvent, payments, publicView, resetPayments } from './payments.mjs';
import { cors, json, problem, readBody, sleep } from './http.mjs';

const DEFAULTS = { latencyMs: 0, tokenTtlSeconds: 300, refreshFails: false, failNextTransactions: 0,
  failNextPayments: 0, slowQuery: null, slowMs: 0, statusDelayMs: 1500, cancelDelayMs: 600, dropStreamAfterEvents: 0, failNextTickets: 0 };
let config = { ...DEFAULTS };
let log = [];
const tickets = new Map();
const streams = new Set();

function record(port, req, url, body) {
  log.push({ port, method: req.method, path: url.pathname, query: Object.fromEntries(url.searchParams),
    authorization: req.headers.authorization ?? null, idempotencyKey: req.headers['idempotency-key'] ?? null,
    lastEventId: req.headers['last-event-id'] ?? null, origin: req.headers.origin ?? null,
    traceparent: req.headers.traceparent ?? null, body: body?.password ? { ...body, password: '***' } : body, at: Date.now() });
}

function visibleAccount(user, id) {
  const account = ACCOUNTS.find((a) => a.id === id);
  if (!account) return null;
  return user.roles.includes('back-office') || account.owner === user.username ? account : null;
}

function accountView(a) {
  return { id: a.id, iban: a.iban, name: a.name, currency: a.currency, balanceMinor: balanceOf(a.id, payments) };
}

async function transactions(res, user, id, url) {
  if (!visibleAccount(user, id)) return problem(res, 404, 'Not found', `No account ${id}`);
  if (config.failNextTransactions > 0) {
    config.failNextTransactions--;
    return problem(res, 500, 'Internal error', 'Transactions are temporarily unavailable');
  }
  const q = (url.searchParams.get('q') ?? '').trim().toLowerCase();
  const page = Number(url.searchParams.get('page') ?? 0);
  const size = Number(url.searchParams.get('size') ?? 20);
  if (!Number.isInteger(page) || page < 0 || !Number.isInteger(size) || size < 1 || size > 100) {
    return problem(res, 400, 'Bad request', 'page >= 0 and 1 <= size <= 100');
  }
  if (config.slowQuery !== null && q === config.slowQuery) await sleep(config.slowMs);
  const matches = TRANSACTIONS[id].filter((t) => !q || `${t.counterparty} ${t.remittanceInfo}`.toLowerCase().includes(q));
  json(res, 200, { total: matches.length, page, size, items: matches.slice(page * size, page * size + size) });
}

function stream(req, res, url, id) {
  const ticket = tickets.get(url.searchParams.get('ticket'));
  tickets.delete(url.searchParams.get('ticket'));
  if (!ticket || ticket.paymentId !== id || ticket.expires < Date.now()) return problem(res, 401, 'Unauthorized', 'Invalid or used ticket');
  const payment = payments.get(id);
  const after = Number(req.headers['last-event-id'] ?? url.searchParams.get('lastEventId') ?? 0);
  res.writeHead(200, { 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-cache', Connection: 'keep-alive' });
  res.write(': connected\n\n'); // flush the headers now, so the browser fires "open"
  let sent = 0;
  const send = (event) => {
    res.write(`id: ${event.seq}\nevent: status\ndata: ${JSON.stringify({ paymentId: id, ...event })}\n\n`);
    if (config.dropStreamAfterEvents > 0 && ++sent >= config.dropStreamAfterEvents) {
      config.dropStreamAfterEvents = 0;
      res.destroy();
    }
  };
  streams.add(res);
  payment.events.filter((e) => e.seq > after).forEach(send);
  const stop = onEvent((p, event) => p.id === id && !res.destroyed && send(event));
  req.on('close', () => { stop(); streams.delete(res); });
}

async function api(req, res, url, body) {
  const path = url.pathname;
  if (req.method === 'POST' && path === '/auth/token') {
    const tokens = login(body.username, body.password, config.tokenTtlSeconds);
    return tokens ? json(res, 200, tokens) : problem(res, 401, 'Unauthorized', 'Wrong username or password');
  }
  if (req.method === 'POST' && path === '/auth/refresh') {
    const tokens = config.refreshFails ? null : refresh(body.refresh_token, config.tokenTtlSeconds);
    return tokens ? json(res, 200, tokens) : problem(res, 401, 'Unauthorized', 'Refresh token invalid or used');
  }
  const streamMatch = path.match(/^\/api\/v1\/payments\/([\w-]+)\/events$/);
  if (req.method === 'GET' && streamMatch) return stream(req, res, url, streamMatch[1]);
  if (!path.startsWith('/api/') && path !== '/auth/logout') return problem(res, 404, 'Not found', path);

  const user = authenticate(req);
  if (typeof user === 'string') {
    return problem(res, 401, 'Unauthorized', `Token ${user}`, {}, { 'WWW-Authenticate': `Bearer error="invalid_token"` });
  }
  if (path === '/auth/logout') { revokeAll(user.username); res.writeHead(204).end(); return; }
  if (path === '/api/v1/me') return json(res, 200, { username: user.username, name: user.name, roles: user.roles });
  if (path === '/api/v1/accounts') {
    const list = ACCOUNTS.filter((a) => user.roles.includes('back-office') || a.owner === user.username);
    return json(res, 200, list.map(accountView));
  }
  const txMatch = path.match(/^\/api\/v1\/accounts\/([\w-]+)\/transactions$/);
  if (txMatch) return transactions(res, user, txMatch[1], url);
  const boMatch = path.match(/^\/api\/v1\/back-office\/accounts\/([\w-]+)$/);
  if (boMatch) {
    if (!user.roles.includes('back-office')) return problem(res, 403, 'Forbidden', 'Back-office role required');
    const account = ACCOUNTS.find((a) => a.id === boMatch[1]);
    return account ? json(res, 200, { ...accountView(account), owner: account.owner }) : problem(res, 404, 'Not found', boMatch[1]);
  }
  if (path === '/api/v1/beneficiaries/lookup') {
    const iban = (url.searchParams.get('iban') ?? '').replace(/\s+/g, '').toUpperCase();
    return BENEFICIARIES[iban] ? json(res, 200, { iban, name: BENEFICIARIES[iban] }) : problem(res, 404, 'Not found', 'Unknown beneficiary');
  }
  if (req.method === 'POST' && path === '/api/v1/payments') {
    if (config.failNextPayments > 0) {
      config.failNextPayments--;
      return problem(res, 503, 'Service unavailable', 'Please try again');
    }
    const result = createPayment(body, req.headers['idempotency-key'], user, config.statusDelayMs);
    if (result.problem) return problem(res, ...result.problem);
    return json(res, 201, result.body, { Location: `/api/v1/payments/${result.body.id}`, 'Idempotent-Replayed': String(result.replayed) });
  }
  if (req.method === 'POST' && path === '/api/v1/stream-tickets') {
    if (config.failNextTickets > 0) {
      config.failNextTickets--;
      return problem(res, 503, 'Service unavailable', 'Please try again');
    }
    const payment = payments.get(body.paymentId);
    if (!payment || payment.owner !== user.username) return problem(res, 404, 'Not found', 'Unknown payment');
    const ticket = randomUUID();
    tickets.set(ticket, { paymentId: payment.id, expires: Date.now() + 30_000 });
    return json(res, 201, { ticket, expiresIn: 30 });
  }
  const payMatch = path.match(/^\/api\/v1\/payments\/([\w-]+)(\/cancel)?$/);
  const payment = payMatch && payments.get(payMatch[1]);
  if (!payment || payment.owner !== user.username) return problem(res, 404, 'Not found', 'Unknown payment');
  if (req.method === 'GET' && !payMatch[2]) return json(res, 200, publicView(payment));
  if (req.method === 'POST' && payMatch[2]) {
    await sleep(config.cancelDelayMs);
    return cancelPayment(payment) ? json(res, 200, publicView(payment))
      : problem(res, 409, 'Conflict', `The payment is already ${payment.status} and can no longer be cancelled`);
  }
  return problem(res, 405, 'Method not allowed', req.method);
}

async function hooks(req, res, url, body) {
  if (url.pathname === '/__mock/requests') {
    if (req.method === 'DELETE') { log = []; return json(res, 200, {}); }
    const path = url.searchParams.get('path');
    return json(res, 200, log.filter((r) => !path || r.path.startsWith(path)));
  }
  if (url.pathname === '/__mock/config') { config = { ...config, ...body }; return json(res, 200, config); }
  if (url.pathname === '/__mock/reset') {
    config = { ...DEFAULTS }; log = []; tickets.clear(); resetAuth(); resetPayments();
    for (const open of streams) open.destroy();
    streams.clear();
    return json(res, 200, {});
  }
  if (url.pathname === '/__mock/state') return json(res, 200, { openStreams: streams.size, payments: payments.size });
  return problem(res, 404, 'Not found', url.pathname);
}

function server(port, handler) {
  http.createServer(async (req, res) => {
    const url = new URL(req.url, `http://localhost:${port}`);
    cors(req, res);
    if (req.method === 'OPTIONS') { res.writeHead(204).end(); return; }
    const body = req.method === 'POST' ? await readBody(req) : undefined;
    if (!url.pathname.startsWith('/__mock')) record(port, req, url, body);
    try {
      if (url.pathname.startsWith('/__mock')) return await hooks(req, res, url, body ?? {});
      if (config.latencyMs) await sleep(config.latencyMs);
      await handler(req, res, url, body ?? {});
    } catch (e) {
      console.error(e);
      if (!res.headersSent) problem(res, 500, 'Internal error', 'mock failure');
    }
  }).listen(port, '127.0.0.1', () => console.log(`mock-api listening on http://localhost:${port}`));
}

server(Number(process.env.MOCK_API_PORT ?? 3000), api);
server(Number(process.env.MOCK_RATES_PORT ?? 3001), (req, res, url) =>
  url.pathname === '/rates' ? json(res, 200, { base: 'EUR', date: '2026-12-01', rates: { TND: 3.41, USD: 1.08, GBP: 0.84 } })
    : problem(res, 404, 'Not found', url.pathname));
