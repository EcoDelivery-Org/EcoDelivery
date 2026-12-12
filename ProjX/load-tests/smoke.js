// Smoke test: a minimal load (2 users, 30 s) to check that the script and the application work
// before any heavier test. It must have no errors at all.
import { COMMON_OPTIONS, SLO_THRESHOLDS, createTestData, reserveAndCancel, summary } from './lib/ecodelivery.js';

const VUS = parseInt(__ENV.VUS || '2', 10);

export const options = Object.assign({}, COMMON_OPTIONS, {
  scenarios: {
    smoke: { executor: 'constant-vus', vus: VUS, duration: __ENV.DURATION || '30s' },
  },
  thresholds: Object.assign({}, SLO_THRESHOLDS, {
    server_errors: ['rate==0'],
    'checks{endpoint:reserve}': ['rate==1'],
  }),
});

export const setup = () => createTestData(VUS, 'smoke');
export default (data) => reserveAndCancel(data);
export const handleSummary = summary('smoke', `${VUS} users`);
