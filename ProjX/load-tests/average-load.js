// Average-load test: the normal load of the Product Specs, 50 concurrent users, to validate
// SLO1 (p95 of a reservation < 500 ms) and SLO3 (5xx rate < 1%).
import { COMMON_OPTIONS, SLO_THRESHOLDS, createTestData, reserveAndCancel, summary } from './lib/ecodelivery.js';

const VUS = parseInt(__ENV.VUS || '50', 10);

export const options = Object.assign({}, COMMON_OPTIONS, {
  scenarios: {
    average: {
      executor: 'ramping-vus',
      stages: [
        { duration: '30s', target: VUS },                    // ramp up
        { duration: __ENV.DURATION || '3m', target: VUS },   // normal load
        { duration: '30s', target: 0 },                      // ramp down
      ],
    },
  },
  thresholds: SLO_THRESHOLDS,
});

export const setup = () => createTestData(VUS, 'average');
export default (data) => reserveAndCancel(data);
export const handleSummary = summary('average-load', `${VUS} concurrent users (SLO1, SLO3)`);
