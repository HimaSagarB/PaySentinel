import { createServer } from 'node:http';
import { DatabaseSync } from 'node:sqlite';
import { readFileSync, mkdirSync } from 'node:fs';
import { createHmac, timingSafeEqual } from 'node:crypto';

const key = process.env.MERCHANT_API_KEY;
if (!key?.startsWith('ps_test_')) throw new Error('Set MERCHANT_API_KEY to a synthetic merchant API key.');
const gateway = process.env.PAYSENTINEL_URL ?? 'http://127.0.0.1:8080';
const directory = new URL('./.data/', import.meta.url);
mkdirSync(directory, { recursive: true });
const db = new DatabaseSync(new URL('./.data/store.sqlite', import.meta.url));
db.exec(`CREATE TABLE IF NOT EXISTS purchases (
  request_key TEXT PRIMARY KEY, product_id TEXT NOT NULL, gateway_order_id TEXT,
  state TEXT NOT NULL DEFAULT 'CREATED', created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
)`);
db.exec(`CREATE TABLE IF NOT EXISTS webhook_events (
  event_id TEXT PRIMARY KEY, event_type TEXT NOT NULL, received_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
)`);
const products = [
  { id: 'notebook', name: 'Engineering notebook', description: 'A synthetic purchase for your first payment.', amountPaise: 49900 },
  { id: 'desk-mat', name: 'Systems desk mat', description: 'A synthetic product for testing another order.', amountPaise: 129900 },
];
async function api(path, body, idempotencyKey) {
  const response = await fetch(gateway + '/api/v1' + path, {
    method: body === undefined ? 'GET' : 'POST',
    headers: { Authorization: 'Bearer ' + key, 'Content-Type': 'application/json', ...(idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : {}) },
    ...(body === undefined ? {} : { body: JSON.stringify(body) }), signal: AbortSignal.timeout(10000),
  });
  if (!response.ok) throw new Error('Gateway request failed (HTTP ' + response.status + ').');
  return response.json();
}
function json(res, status, body) { res.writeHead(status, { 'Content-Type': 'application/json' }); res.end(JSON.stringify(body)); }
async function readJson(req) {
  let raw = ''; for await (const chunk of req) { raw += chunk; if (Buffer.byteLength(raw) > 2048) throw new Error('Request too large.'); }
  return JSON.parse(raw);
}
async function readRaw(req, limit = 65536) {
  const chunks = []; let length = 0;
  for await (const chunk of req) { length += chunk.length; if (length > limit) throw new Error('Webhook request too large.'); chunks.push(chunk); }
  return Buffer.concat(chunks).toString('utf8');
}
function verifiedWebhook(req, raw) {
  const secret = process.env.PAYSENTINEL_WEBHOOK_SECRET;
  const timestamp = req.headers['x-paysentinel-timestamp'];
  const signature = req.headers['x-paysentinel-signature'];
  if (!secret || typeof timestamp !== 'string' || !/^\d{10}$/.test(timestamp) ||
      Math.abs(Date.now() / 1000 - Number(timestamp)) > 300 || typeof signature !== 'string') return false;
  const expected = 'v1=' + createHmac('sha256', secret).update(timestamp + '.' + raw).digest('hex');
  const supplied = Buffer.from(signature); const correct = Buffer.from(expected);
  return supplied.length === correct.length && timingSafeEqual(supplied, correct);
}
const server = createServer(async (req, res) => {
  res.setHeader('Cache-Control', 'no-store');res.setHeader('X-Content-Type-Options', 'nosniff');res.setHeader('Referrer-Policy', 'no-referrer');
  try {
    const url = new URL(req.url, 'http://127.0.0.1:4173');
    if (req.method === 'POST' && url.pathname === '/webhooks/paysentinel') {
      const raw = await readRaw(req);
      if (!verifiedWebhook(req, raw)) return json(res, 401, { error: 'Invalid webhook signature or timestamp.' });
      const event = JSON.parse(raw);
      if (event.id !== req.headers['x-paysentinel-event-id'] || typeof event.eventType !== 'string')
        return json(res, 400, { error: 'Invalid webhook envelope.' });
      const inserted = db.prepare('INSERT INTO webhook_events(event_id,event_type) VALUES (?,?) ON CONFLICT DO NOTHING').run(event.id, event.eventType);
      if (inserted.changes === 1 && event.eventType === 'payment.captured' && typeof event.payload?.orderId === 'string')
        db.prepare("UPDATE purchases SET state='PAID' WHERE gateway_order_id=?").run(event.payload.orderId);
      return json(res, 200, { accepted: true, duplicate: inserted.changes === 0 });
    }
    if (req.method === 'GET' && url.pathname === '/api/products') return json(res, 200, products);
    if (req.method === 'POST' && url.pathname === '/api/purchases') {
      // Same-origin storefront only: no permissive CORS and no cookie-based merchant auth.
      if (req.headers['content-type'] !== 'application/json') return json(res, 415, { error: 'JSON required.' });
      const body = await readJson(req);
      if (typeof body.requestKey !== 'string' || !/^[0-9a-f-]{36}$/.test(body.requestKey)) return json(res, 400, { error: 'Valid request key required.' });
      const product = products.find(p => p.id === body.productId);
      if (!product) return json(res, 400, { error: 'Unknown product.' });
      db.prepare('INSERT INTO purchases(request_key,product_id) VALUES (?,?) ON CONFLICT DO NOTHING').run(body.requestKey, product.id);
      const purchase = db.prepare('SELECT * FROM purchases WHERE request_key=?').get(body.requestKey);
      if (purchase.product_id !== product.id) return json(res, 409, { error: 'Request key conflicts with another product.' });
      const order = purchase.gateway_order_id ? await api('/orders/' + purchase.gateway_order_id) : await api('/orders', {
        merchantReference: 'store-' + body.requestKey, amountPaise: product.amountPaise, currency: 'INR',
        description: product.name, metadata: { productId: product.id }, expiresInSeconds: 3600,
      }, body.requestKey);
      db.prepare('UPDATE purchases SET gateway_order_id=?,state=? WHERE request_key=?').run(order.id, order.status, body.requestKey);
      if (order.status === 'PAID') return json(res, 409, { error: 'This purchase is already paid.' });
      const session = await api('/orders/' + order.id + '/checkout-sessions', {});
      return json(res, 201, { requestKey: body.requestKey, checkoutUrl: session.checkoutUrl });
    }
    if (req.method === 'GET' && url.pathname.startsWith('/api/purchases/')) {
      const requestKey = url.pathname.slice('/api/purchases/'.length);
      const row = db.prepare('SELECT * FROM purchases WHERE request_key=?').get(requestKey);
      if (!row?.gateway_order_id) return json(res, 404, { error: 'Purchase not found.' });
      const order = await api('/orders/' + row.gateway_order_id);
      db.prepare('UPDATE purchases SET state=? WHERE request_key=?').run(order.status, requestKey);
      return json(res, 200, { status: order.status, orderId: order.id, amountPaise: order.amountPaise });
    }
    const file = req.method === 'GET' ? ({ '/': ['index.html', 'text/html'], '/store.js': ['store.js', 'text/javascript'], '/style.css': ['style.css', 'text/css'] })[url.pathname] : null;
    if (!file) return json(res, 404, { error: 'Not found.' });
    res.setHeader('Content-Security-Policy', "default-src 'self'; script-src 'self'; style-src 'self'; frame-ancestors 'none'; base-uri 'none'");
    res.writeHead(200, { 'Content-Type': file[1] });res.end(readFileSync(new URL('./public/' + file[0], import.meta.url)));
  } catch (error) { json(res, 502, { error: error.message.startsWith('Gateway request failed') ? error.message : 'Could not complete the synthetic purchase.' }); }
});
server.listen(Number(process.env.PORT ?? 4173), '127.0.0.1', () => console.log('Synthetic merchant storefront: http://127.0.0.1:' + (process.env.PORT ?? 4173)));
for (const signal of ['SIGINT', 'SIGTERM']) process.on(signal, () => server.close(() => { db.close();process.exit(0); }));
