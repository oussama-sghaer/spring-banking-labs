// Payments for the mock API: validation as problem details, idempotency keys, a status timeline, cancel.
import { randomUUID } from 'node:crypto';
import { ACCOUNTS, balanceOf } from './data.mjs';

export const payments = new Map();
const byKey = new Map();
const listeners = new Set();

export function ibanIsValid(iban) {
  const compact = String(iban ?? '').replace(/\s+/g, '').toUpperCase();
  if (!/^[A-Z]{2}\d{2}[A-Z0-9]{10,30}$/.test(compact)) return false;
  const rearranged = compact.slice(4) + compact.slice(0, 4);
  const digits = rearranged.replace(/[A-Z]/g, (c) => String(c.charCodeAt(0) - 55));
  let remainder = 0;
  for (const d of digits) remainder = (remainder * 10 + Number(d)) % 97;
  return remainder === 1;
}

function fieldErrors(body, user) {
  const errors = [];
  const add = (field, code, message) => errors.push({ field, code, message });
  const account = ACCOUNTS.find((a) => a.id === body.debitAccountId);
  if (!account || account.owner !== user.username) add('debitAccountId', 'NOT_YOUR_ACCOUNT', 'Choose one of your accounts');
  if (!ibanIsValid(body.creditorIban)) add('creditorIban', 'INVALID_IBAN', 'This IBAN is not valid');
  else if (account && account.iban === String(body.creditorIban).replace(/\s+/g, '').toUpperCase()) {
    add('creditorIban', 'SAME_ACCOUNT', 'You cannot pay the account you pay from');
  }
  if (!body.creditorName || String(body.creditorName).length > 70) add('creditorName', 'REQUIRED', 'Enter the beneficiary name (70 characters max)');
  if (!Number.isInteger(body.amountMinor) || body.amountMinor <= 0) add('amountMinor', 'INVALID_AMOUNT', 'Enter an amount above zero');
  else if (account && body.amountMinor > balanceOf(account.id, payments)) add('amountMinor', 'INSUFFICIENT_FUNDS', 'The amount is above your balance');
  if (body.currency !== 'EUR') add('currency', 'UNSUPPORTED_CURRENCY', 'Only EUR payments are supported');
  if (String(body.reference ?? '').length > 140) add('reference', 'TOO_LONG', 'The reference is limited to 140 characters');
  else if (/BLOCKED/i.test(body.reference ?? '')) add('reference', 'SCREENING', 'This reference was rejected by payment screening');
  return errors;
}

function sameBody(a, b) {
  const keys = ['debitAccountId', 'creditorIban', 'creditorName', 'amountMinor', 'currency', 'reference'];
  return keys.every((k) => JSON.stringify(a[k] ?? null) === JSON.stringify(b[k] ?? null));
}

function addEvent(payment, status) {
  payment.status = status;
  const event = { seq: payment.events.length + 1, status, at: new Date().toISOString() };
  payment.events.push(event);
  for (const listener of listeners) listener(payment, event);
}

function schedule(payment, delayMs) {
  setTimeout(() => {
    if (payment.status !== 'PENDING') return;
    addEvent(payment, 'BOOKED');
    setTimeout(() => addEvent(payment, /REJECT/i.test(payment.reference ?? '') ? 'REJECTED' : 'COMPLETED'), delayMs);
  }, delayMs);
}

/** Returns { status, body, replayed } or { problem: [status, title, detail, extra] }. */
export function createPayment(body, key, user, statusDelayMs) {
  if (!key || key.length > 64) return { problem: [400, 'Idempotency-Key required', 'Send an Idempotency-Key header (1-64 characters)'] };
  const previous = byKey.get(`${user.username}:${key}`);
  if (previous) {
    if (!sameBody(previous.request, body)) {
      return { problem: [409, 'Idempotency-Key reused', 'This key was already used for a different payment'] };
    }
    return { status: 201, body: publicView(previous.payment), replayed: true };
  }
  const errors = fieldErrors(body, user);
  if (errors.length) return { problem: [422, 'Validation failed', 'Some fields are not valid', { errors }] };
  const payment = {
    id: `PAY-${randomUUID().slice(0, 8).toUpperCase()}`, owner: user.username, ...body,
    creditorIban: String(body.creditorIban).replace(/\s+/g, '').toUpperCase(),
    createdAt: new Date().toISOString(), status: 'PENDING', events: [],
  };
  addEvent(payment, 'PENDING');
  payments.set(payment.id, payment);
  byKey.set(`${user.username}:${key}`, { request: body, payment });
  schedule(payment, statusDelayMs);
  return { status: 201, body: publicView(payment), replayed: false };
}

export function cancelPayment(payment) {
  if (payment.status !== 'PENDING') return false;
  addEvent(payment, 'CANCELLED');
  return true;
}

export function publicView(p) {
  const { owner, events, ...rest } = p;
  return { ...rest, events: events.map((e) => ({ ...e })) };
}

export function onEvent(listener) {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

export function resetPayments() {
  payments.clear();
  byKey.clear();
}
