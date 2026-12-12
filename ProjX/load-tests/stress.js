// Stress test: twice the normal load (100 users) for several minutes, to see whether the SLOs
// still hold above the expected load.
import { COMMON_OPTIONS, SLO_THRESHOLDS, createTestData, reserveAndCancel, summary } from './lib/ecodelivery.js';

const VUS = parseInt(__ENV.VUS || '100', 10);

export const options = Object.assign({}, COMMON_OPTIONS, {
  scenarios: {
    stress: {
      executor: 'ramping-vus',
      stages: [
        { duration: '1m', target: VUS },                     // ramp up
        { duration: __ENV.DURATION || '5m', target: VUS },   // above-average load
        { duration: '1m', target: 0 },                       // ramp down
      ],
    },
  },
  thresholds: SLO_THRESHOLDS,
});

export const setup = () => createTestData(VUS, 'stress');
export default (data) => reserveAndCancel(data);
export const handleSummary = summary('stress', `${VUS} concurrent users (2x the normal load)`);
