// ECO-52: what every load test of EcoDelivery shares - the test data, the user journey, the SLO
// thresholds and the report. Each test type (smoke.js, average-load.js, ...) only sets its load
// profile and the thresholds that apply to it.
import http from 'k6/http';
import exec from 'k6/execution';
import { check, fail, sleep } from 'k6';
import { Rate } from 'k6/metrics';

export const BASE_URL = (__ENV.BASE_URL || 'http://localhost:3000').replace(/\/$/, '');
const RUN = `${Date.now()}`;

// SLO3: responses with a 5xx status (or no response at all) out of the users' requests
export const serverErrors = new Rate('server_errors');

/** SLO1 and SLO3 of the Product Specs (Table 4), and a check that the load is really valid. */
export const SLO_THRESHOLDS = {
  'http_req_duration{endpoint:reserve}': ['p(95)<500'],   // SLO1
  server_errors: ['rate<0.01'],                           // SLO3
  // a quick 409 must not make SLO1 pass: the reservations have to be created
  'checks{endpoint:reserve}': ['rate>0.99'],
};

export const COMMON_OPTIONS = {
  setupTimeout: '10m',
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

function params(token, tags) {
  const headers = { 'Content-Type': 'application/json' };
  if (token) headers.Authorization = `Bearer ${token}`;
  return { headers, tags };
}

function post(path, body, token, tags) {
  return http.post(`${BASE_URL}/api${path}`, body === null ? null : JSON.stringify(body), params(token, tags));
}

function created(res, what) {
  if (res.status !== 200 && res.status !== 201) {
    fail(`setup: could not create ${what} (${res.status}): ${res.body}`);
  }
  return res.json();
}

/**
 * Test data, created once through the API: one company, one hub and, for each virtual user, a
 * courier with a bike of their own, so that every reservation is valid.
 */
export function createTestData(users, label) {
  const status = http.get(`${BASE_URL}/api/auth/status`);
  if (status.status !== 200) fail(`the application is not reachable at ${BASE_URL} (${status.status})`);

  let token = null;
  if (status.json('securityEnabled')) {
    if (!__ENV.ADMIN_EMAIL || !__ENV.ADMIN_PASSWORD) fail('security is enabled: set ADMIN_EMAIL and ADMIN_PASSWORD');
    token = created(post('/auth/login', { email: __ENV.ADMIN_EMAIL, password: __ENV.ADMIN_PASSWORD }, null,
      { endpoint: 'setup' }), 'a session (login)').accessToken;
  }

  const tags = { endpoint: 'setup' };
  const run = `${label} ${RUN}`;
  const company = created(post('/companies', { name: `Load test ${run}` }, token, tags), 'the company');
  const hub = created(post('/hubs', {
    name: `Load test hub ${run}`, address: 'Universidade de Aveiro', capacity: users,
    latitude: 40.6303, longitude: -8.6575, boundaryRadiusMeters: 50,
  }, token, tags), 'the hub');

  const pairs = [];
  for (let i = 1; i <= users; i++) {
    const courier = created(post('/couriers', {
      name: `Load courier ${i}`, email: `load-${label}-${RUN}-${i}@ecodelivery.test`, phone: null,
      companyId: company.id,
    }, token, tags), `courier ${i}`);
    const bike = created(post('/bikes', {
      serialNumber: `LOAD-${label.toUpperCase()}-${RUN}-${i}`, model: 'Load test', cargoCapacityKg: 100,
      hubId: hub.id, batteryLevel: 100, status: 'AVAILABLE',
    }, token, tags), `bike ${i}`);
    pairs.push({ courierId: courier.id, bikeId: bike.id });
  }
  return { token, users: pairs };
}

/**
 * The journey of one virtual user: reserve their bike (POST /api/reservations) and cancel the
 * reservation, which makes the bike available again. {@code thinkTime} is the pause of a courier
 * between two reservations (none in arrival-rate tests, where k6 sets the pace).
 */
export function reserveAndCancel(data, thinkTime = 1) {
  const user = data.users[(exec.vu.idInTest - 1) % data.users.length];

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

  if (thinkTime > 0) sleep(thinkTime);
}

function measured(metric, expression) {
  const stat = expression.split(/[<>=!]/)[0].trim();
  const v = metric.values[stat];
  if (v === undefined) return 'n/a';
  if (stat === 'rate') return `${(v * 100).toFixed(2)} %`;
  if (stat === 'count') return `${v}`;
  return `${v.toFixed(1)} ms`;
}

/**
 * handleSummary for every test type: a PASS/FAIL line per threshold on the console, and every
 * metric in results/<type>-summary.json, kept as evidence.
 */
export function summary(type, description, extraLines = () => []) {
  return function (data) {
    const lines = ['', `EcoDelivery ${type} test - ${description}`, ''];
    for (const [name, metric] of Object.entries(data.metrics)) {
      if (!metric.thresholds) continue;
      for (const [expression, result] of Object.entries(metric.thresholds)) {
        lines.push(`  ${result.ok ? 'PASS' : 'FAIL'}  ${`${name}: ${expression}`.padEnd(52)} measured: ${measured(metric, expression)}`);
      }
    }
    const reqs = data.metrics.http_reqs.values;
    const reserve = data.metrics['http_req_duration{endpoint:reserve}'];
    lines.push('', `  requests: ${reqs.count} (${reqs.rate.toFixed(1)}/s)`);
    if (reserve) {
      const r = reserve.values;
      lines.push(`  reservation latency: avg ${r.avg.toFixed(1)} ms, p95 ${r['p(95)'].toFixed(1)} ms, `
        + `p99 ${r['p(99)'].toFixed(1)} ms, max ${r.max.toFixed(1)} ms`);
    }
    lines.push(...extraLines(data), '');
    const out = __ENV.SUMMARY_DIR || 'results';
    return {
      stdout: lines.join('\n'),
      [`${out}/${type}-summary.json`]: JSON.stringify(data, null, 2),
    };
  };
}
