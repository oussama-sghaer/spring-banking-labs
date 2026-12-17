// Small HTTP helpers for the mock API (no dependencies).
export const PORTAL_ORIGIN = 'http://localhost:4300'; // the labs' ng serve (LedgerFlow's portal uses 4200)

export function cors(req, res) {
  const origin = req.headers.origin;
  if (origin === PORTAL_ORIGIN || origin === 'http://127.0.0.1:4300') {
    res.setHeader('Access-Control-Allow-Origin', origin);
    res.setHeader('Vary', 'Origin');
    res.setHeader('Access-Control-Allow-Headers', 'Authorization, Content-Type, Idempotency-Key, Last-Event-ID, traceparent');
    res.setHeader('Access-Control-Allow-Methods', 'GET, POST, DELETE, OPTIONS');
    res.setHeader('Access-Control-Expose-Headers', 'Idempotent-Replayed, WWW-Authenticate, Location');
  }
}

export function json(res, status, body, headers = {}) {
  res.writeHead(status, { 'Content-Type': 'application/json', ...headers });
  res.end(JSON.stringify(body));
}

/** RFC 9457 problem details, with optional field errors ({field, code, message}). */
export function problem(res, status, title, detail, extra = {}, headers = {}) {
  res.writeHead(status, { 'Content-Type': 'application/problem+json', ...headers });
  res.end(JSON.stringify({ type: 'about:blank', title, status, detail, ...extra }));
}

export async function readBody(req) {
  const chunks = [];
  for await (const chunk of req) chunks.push(chunk);
  const text = Buffer.concat(chunks).toString('utf8');
  if (!text) return {};
  if ((req.headers['content-type'] ?? '').includes('application/x-www-form-urlencoded')) {
    return Object.fromEntries(new URLSearchParams(text));
  }
  try {
    return JSON.parse(text);
  } catch {
    return { __invalidJson: text };
  }
}

export const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
