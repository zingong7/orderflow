import http from 'k6/http';
import { check } from 'k6';
import { Trend } from 'k6/metrics';

// Product reads are heavily skewed in practice: a small set of items takes most
// of the traffic. Reading uniformly would understate what a cache actually buys.
const HOT_SHARE = 0.2;
const HOT_TRAFFIC = 0.8;

const ids = JSON.parse(open(__ENV.IDS_FILE || './results/product-ids.json'));
const hotCount = Math.max(1, Math.floor(ids.length * HOT_SHARE));

const readLatency = new Trend('product_read_ms', true);

export const options = {
  scenarios: {
    reads: {
      executor: 'constant-vus',
      vus: Number(__ENV.VUS || 50),
      duration: __ENV.DURATION || '60s',
      gracefulStop: '10s',
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
  },
  // p(99) is not in k6's default set, and the tail is the point here.
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

function pickId() {
  if (Math.random() < HOT_TRAFFIC) {
    return ids[Math.floor(Math.random() * hotCount)];
  }
  return ids[hotCount + Math.floor(Math.random() * (ids.length - hotCount))];
}

export default function () {
  const res = http.get(`${__ENV.BASE_URL || 'http://localhost:8082'}/api/products/${pickId()}`, {
    tags: { name: 'GET /api/products/:id' },
  });

  readLatency.add(res.timings.duration);
  check(res, { 'status is 200': (r) => r.status === 200 });
}

export function handleSummary(data) {
  const out = __ENV.SUMMARY_FILE || './results/summary.json';
  return { [out]: JSON.stringify(data, null, 2) };
}
