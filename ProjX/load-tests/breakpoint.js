// Breakpoint test: the arrival rate of reservations grows steadily until the application stops
// meeting SLO1 or SLO3; k6 then stops the test. The result is the capacity: the reservation rate
// reached when it broke. Failing is the expected outcome of this test.
import exec from 'k6/execution';
import { Gauge } from 'k6/metrics';
import { COMMON_OPTIONS, createTestData, reserveAndCancel, summary } from './lib/ecodelivery.js';

const MAX_RATE = parseInt(__ENV.MAX_RATE || '1500', 10);       // reservations per second at the end
const MAX_VUS = parseInt(__ENV.MAX_VUS || '600', 10);
const RAMP_MINUTES = parseFloat(__ENV.RAMP_MINUTES || '10');
const START_RATE = 5;

// the arrival rate k6 was asked for at the last iteration started
const targetRate = new Gauge('target_rate');

export const options = Object.assign({}, COMMON_OPTIONS, {
  scenarios: {
    breakpoint: {
      executor: 'ramping-arrival-rate',
      startRate: START_RATE,
      timeUnit: '1s',
      preAllocatedVUs: Math.min(50, MAX_VUS),
      maxVUs: MAX_VUS,
      stages: [{ duration: `${RAMP_MINUTES * 60}s`, target: MAX_RATE }],
    },
  },
  thresholds: {
    'http_req_duration{endpoint:reserve}': [{ threshold: 'p(95)<500', abortOnFail: true, delayAbortEval: '10s' }],
    server_errors: [{ threshold: 'rate<0.01', abortOnFail: true, delayAbortEval: '10s' }],
    'checks{endpoint:reserve}': [{ threshold: 'rate>0.99', abortOnFail: true, delayAbortEval: '10s' }],
  },
});

export const setup = () => createTestData(MAX_VUS, 'breakpoint');

export default function (data) {
  const elapsed = (Date.now() - exec.scenario.startTime) / 1000;
  targetRate.add(START_RATE + (MAX_RATE - START_RATE) * Math.min(elapsed / (RAMP_MINUTES * 60), 1));
  reserveAndCancel(data, 0);
}

export const handleSummary = summary('breakpoint', `arrival rate up to ${MAX_RATE} reservations/s`, (data) => {
  const reached = data.metrics.target_rate ? data.metrics.target_rate.values.value : 0;
  const dropped = data.metrics.dropped_iterations ? data.metrics.dropped_iterations.values.count : 0;
  const iterations = data.metrics.iterations.values;
  return [
    `  reservations: ${iterations.count} (${iterations.rate.toFixed(1)}/s on average); dropped (no free user): ${dropped}`,
    `  rate reached when the test ended: ${reached.toFixed(1)} reservations/s`
      + (Object.values(data.metrics).some(m => m.thresholds && Object.values(m.thresholds).some(t => !t.ok))
        ? '  <- breakpoint (an SLO was no longer met)' : '  (no breakpoint found: raise MAX_RATE / MAX_VUS)'),
  ];
});
