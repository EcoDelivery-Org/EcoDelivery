// ECO-52: k6 load test validating SLO1 and SLO3 of the Product Specs (Table 4).
//
// SLO1: p95 response time of a reservation request below 500 ms with 50 concurrent users.
// SLO3: HTTP 5xx rate below 1% with 50 concurrent users making valid reservation requests.
//
// Each virtual user is a courier with a bike of their own, so every request is valid: it reserves
// the bike (POST /api/reservations) and cancels the reservation, which makes the bike available
// again for the next iteration. A failed threshold makes k6 exit with a non-zero code.
//
//   k6 run -e BASE_URL=http://localhost:3000 -e ADMIN_EMAIL=... -e ADMIN_PASSWORD=... reservation-slo.js
import http from 'k6/http';
import { check, fail, sleep } from 'k6';
import { Rate } from 'k6/metrics';

const BASE_URL = (__ENV.BASE_URL || 'http://localhost:3000').replace(/\/$/, '');
const VUS = parseInt(__ENV.VUS || '50', 10);
const DURATION = __ENV.DURATION || '2m';
const RUN = `${Date.now()}`;

// SLO3: responses with a 5xx status (or no response at all) out of all requests made by the users
const serverErrors = new Rate('server_errors');

export const options = {
  scenarios: {
    reservations: {
      executor: 'ramping-vus',
      startVUs: 0,
      stages: [
        { duration: '20s', target: VUS },   // ramp up
        { duration: DURATION, target: VUS }, // 50 concurrent users
        { duration: '10s', target: 0 },     // ramp down
      ],
      gracefulRampDown: '10s',
    },
  },
  thresholds: {
    'http_req_duration{endpoint:reserve}': ['p(95)<500'],  // SLO1
    server_errors: ['rate<0.01'],                          // SLO3
    // the requests must really succeed: a fast 409 would make SLO1 pass for the wrong reason
    'checks{endpoint:reserve}': ['rate>0.99'],
  },
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

function headers(token) {
  const h = { 'Content-Type': 'application/json' };
  if (token) h.Authorization = `Bearer ${token}`;
  return { headers: h };
}

function post(path, body, token, tags) {
  return http.post(`${BASE_URL}/api${path}`, body === null ? null : JSON.stringify(body),
    Object.assign(headers(token), { tags }));
}

function created(res, what) {
  if (res.status !== 200 && res.status !== 201) {
    fail(`setup: could not create ${what} (${res.status}): ${res.body}`);
  }
  return res.json();
}

// Test data, created once through the API: one company, one hub and a courier and bike per user.
export function setup() {
  const status = http.get(`${BASE_URL}/api/auth/status`);
  if (status.status !== 200) fail(`the application is not reachable at ${BASE_URL} (${status.status})`);

  let token = null;
  if (status.json('securityEnabled')) {
    if (!__ENV.ADMIN_EMAIL || !__ENV.ADMIN_PASSWORD) fail('security is enabled: set ADMIN_EMAIL and ADMIN_PASSWORD');
    const login = post('/auth/login', { email: __ENV.ADMIN_EMAIL, password: __ENV.ADMIN_PASSWORD }, null,
      { endpoint: 'setup' });
    token = created(login, 'a session (login)').accessToken;
  }

  const tags = { endpoint: 'setup' };
  const company = created(post('/companies', { name: `Load test ${RUN}` }, token, tags), 'the company');
  const hub = created(post('/hubs', {
    name: `Load test hub ${RUN}`, address: 'Universidade de Aveiro', capacity: VUS,
    latitude: 40.6303, longitude: -8.6575, boundaryRadiusMeters: 50,
  }, token, tags), 'the hub');

  const users = [];
  for (let i = 1; i <= VUS; i++) {
    const courier = created(post('/couriers', {
      name: `Load courier ${i}`, email: `load-${RUN}-${i}@ecodelivery.test`, phone: null, companyId: company.id,
    }, token, tags), `courier ${i}`);
    const bike = created(post('/bikes', {
      serialNumber: `LOAD-${RUN}-${i}`, model: 'Load test', cargoCapacityKg: 100, hubId: hub.id,
      batteryLevel: 100, status: 'AVAILABLE',
    }, token, tags), `bike ${i}`);
    users.push({ courierId: courier.id, bikeId: bike.id });
  }
  return { token, users };
}

export default function (data) {
  const user = data.users[(__VU - 1) % data.users.length];

  const reserve = post('/reservations', { courierId: user.courierId, bikeId: user.bikeId }, data.token,
    { endpoint: 'reserve', name: 'POST /api/reservations' });
  serverErrors.add(reserve.status === 0 || reserve.status >= 500);
  const reserved = check(reserve, { 'reservation created (201)': (r) => r.status === 201 },
    { endpoint: 'reserve' });

  if (reserved) {
    const cancel = post(`/reservations/${reserve.json('id')}/cancel`, null, data.token,
      { endpoint: 'cancel', name: 'POST /api/reservations/{id}/cancel' });
    serverErrors.add(cancel.status === 0 || cancel.status >= 500);
    check(cancel, { 'reservation cancelled (200)': (r) => r.status === 200 }, { endpoint: 'cancel' });
  }

  sleep(1);   // think time of a courier between two requests
}

const SLOS = [
  ['SLO1', 'p95 of POST /api/reservations < 500 ms', 'http_req_duration{endpoint:reserve}', 'p(95)', 'ms'],
  ['SLO3', 'HTTP 5xx rate < 1%', 'server_errors', 'rate', '%'],
  ['    ', 'reservations created (valid load) > 99%', 'checks{endpoint:reserve}', 'rate', '%'],
];

function value(metric, stat, unit) {
  const v = metric.values[stat];
  return unit === '%' ? `${(v * 100).toFixed(2)} %` : `${v.toFixed(1)} ms`;
}

// The SLO verdicts on the console, and every metric in a JSON file kept as evidence.
export function handleSummary(data) {
  const lines = ['', `EcoDelivery SLO validation - ${VUS} concurrent users`, ''];
  for (const [id, text, name, stat, unit] of SLOS) {
    const metric = data.metrics[name];
    const ok = metric && Object.values(metric.thresholds).every(t => t.ok);
    lines.push(`  ${ok ? 'PASS' : 'FAIL'}  ${id}  ${text.padEnd(42)} measured: ${metric ? value(metric, stat, unit) : 'n/a'}`);
  }
  const reqs = data.metrics.http_reqs.values;
  const reserve = data.metrics['http_req_duration{endpoint:reserve}'].values;
  lines.push('', `  requests: ${reqs.count} (${reqs.rate.toFixed(1)}/s); reservation latency: `
    + `avg ${reserve.avg.toFixed(1)} ms, p99 ${reserve['p(99)'].toFixed(1)} ms, max ${reserve.max.toFixed(1)} ms`, '');
  const out = __ENV.SUMMARY_DIR || 'results';
  return {
    stdout: lines.join('\n'),
    [`${out}/reservation-slo-summary.json`]: JSON.stringify(data, null, 2),
  };
}
