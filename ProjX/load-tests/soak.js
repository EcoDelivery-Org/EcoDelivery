// Soak test: the normal load (50 users) for a long time (default 1 h), to find what only shows
// over time - memory leaks, connections not returned to the pool, a growing database. The SLOs
// must hold until the end.
import { COMMON_OPTIONS, SLO_THRESHOLDS, createTestData, reserveAndCancel, summary } from './lib/ecodelivery.js';

const VUS = parseInt(__ENV.VUS || '50', 10);

export const options = Object.assign({}, COMMON_OPTIONS, {
  scenarios: {
    soak: {
      executor: 'ramping-vus',
      stages: [
        { duration: '2m', target: VUS },                     // ramp up
        { duration: __ENV.DURATION || '1h', target: VUS },   // normal load, for long
        { duration: '2m', target: 0 },                       // ramp down
      ],
    },
  },
  thresholds: SLO_THRESHOLDS,
});

export const setup = () => createTestData(VUS, 'soak');
export default (data) => reserveAndCancel(data);
export const handleSummary = summary('soak', `${VUS} users for ${__ENV.DURATION || '1h'}`);
