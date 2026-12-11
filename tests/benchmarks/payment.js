import http from 'k6/http';
import { check } from 'k6';

const base = __ENV.BASE_URL || 'http://host.docker.internal:8080';
const key = __ENV.API_KEY;
const workload = __ENV.WORKLOAD || 'status_reads';
const duration = __ENV.DURATION || '15s';
const vus = Number(__ENV.VUS || 10);
export const options = {
  vus, duration,
  summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(90)', 'p(95)', 'p(99)'],
  thresholds: { http_req_failed: ['rate<0.01'] },
  tags: { workload },
};

const auth = { Authorization: `Bearer ${key}`, 'Content-Type': 'application/json' };
const parse = (response) => { try { return response.json(); } catch { return {}; } };
const post = (path, body, headers = auth) => http.post(`${base}${path}`, JSON.stringify(body), { headers, timeout: '20s' });

export default function () {
  if (workload === 'status_reads') {
    const response = http.get(`${base}/api/v1/overview`, { headers: auth });
    check(response, { 'overview 200': r => r.status === 200 });
    return;
  }
  if (workload === 'duplicate_payment_requests') {
    const response = post('/api/v1/checkout/payments', { method: 'UPI', instrument: 'upi_success' },
      { 'Content-Type': 'application/json', 'X-Checkout-Token': __ENV.CHECKOUT_TOKEN, 'Idempotency-Key': __ENV.PAYMENT_KEY });
    check(response, { 'replay captured': r => r.status === 200 && parse(r).state === 'CAPTURED' });
    if (response.status !== 200) console.error(`duplicate_response_status=${response.status}`);
    return;
  }
  const reference = `BENCH-${__VU}-${__ITER}-${Date.now()}`;
  const orderResponse = post('/api/v1/orders', { merchantReference: reference, amountPaise: 100000, currency: 'INR', description: 'Synthetic benchmark', metadata: {}, expiresInSeconds: 3600 },
    { ...auth, 'Idempotency-Key': `${__VU}-${__ITER}-${Date.now()}` });
  if (!check(orderResponse, { 'order created': r => r.status === 200 || r.status === 201 })) return;
  const order = parse(orderResponse);
  const checkoutResponse = post(`/api/v1/orders/${order.id}/checkout-sessions`, {});
  if (!check(checkoutResponse, { 'checkout created': r => r.status === 200 || r.status === 201 })) return;
  const token = parse(checkoutResponse).checkoutUrl?.split('#token=')[1];
  if (!token) return;
  const paid = post('/api/v1/checkout/payments', { method: 'UPI', instrument: 'upi_success' },
    { 'Content-Type': 'application/json', 'X-Checkout-Token': token, 'Idempotency-Key': `${__VU}-${__ITER}-payment` });
  check(paid, { 'payment captured': r => r.status === 200 && parse(r).state === 'CAPTURED' });
  if (paid.status !== 200 || parse(paid).state !== 'CAPTURED') console.error(`payment_response_status=${paid.status} state=${parse(paid).state}`);
}
