// Spike test: a sudden burst of 200 users (4x the normal load, e.g. all shifts starting at once)
// that disappears as quickly. The application must keep answering without server errors; the
// latency may degrade, but within 2 s.
import { COMMON_OPTIONS, createTestData, reserveAndCancel, summary } from './lib/ecodelivery.js';

const VUS = parseInt(__ENV.VUS || '200', 10);

export const options = Object.assign({}, COMMON_OPTIONS, {
  scenarios: {
    spike: {
      executor: 'ramping-vus',
      stages: [
        { duration: '10s', target: VUS },                     // sudden rise
        { duration: __ENV.DURATION || '1m', target: VUS },    // short peak
        { duration: '10s', target: 0 },                       // sudden drop
      ],
    },
  },
  thresholds: {
    'http_req_duration{endpoint:reserve}': ['p(95)<2000'],
    server_errors: ['rate<0.01'],
    'checks{endpoint:reserve}': ['rate>0.99'],
  },
});

export const setup = () => createTestData(VUS, 'spike');
export default (data) => reserveAndCancel(data);
export const handleSummary = summary('spike', `sudden burst of ${VUS} users`);
