import http from 'k6/http';
import { check } from 'k6';
import { Counter, Rate } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const API_KEY = __ENV.K6_API_KEY || '';
const DURATION = __ENV.K6_DURATION || '3m';
const TARGET_RPS = Number(__ENV.K6_RPS || 84); // 84 req/s ~= 5,040 alerts/min

const acceptedAlerts = new Counter('pulseops_alerts_accepted');
const acceptanceRate = new Rate('pulseops_acceptance_rate');

export const options = {
  scenarios: {
    sustained_alert_burst: {
      executor: 'constant-arrival-rate',
      rate: TARGET_RPS,
      timeUnit: '1s',
      duration: DURATION,
      preAllocatedVUs: 50,
      maxVUs: 200,
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<500'],
    pulseops_acceptance_rate: ['rate>0.99'],
  },
};

const SERVICES = ['checkout-api', 'payments-worker', 'auth-edge', 'inventory-db', 'search-indexer'];
const SEVERITIES = ['CRITICAL', 'HIGH', 'MEDIUM'];

export function setup() {
  if (!API_KEY) {
    throw new Error('K6_API_KEY environment variable is required to authenticate webhook ingestion requests.');
  }
}

export default function () {
  const idx = (__VU * 100000 + __ITER) % SERVICES.length;
  const service = SERVICES[idx];
  const severity = SEVERITIES[(__VU + __ITER) % SEVERITIES.length];
  // Rotate 250 label shards so storm deduplication and rule evaluation both get exercised under burst traffic.
  const bucket = (__VU * 37 + __ITER) % 250;

  const payload = JSON.stringify({
    event_id: `k6-${__VU}-${__ITER}-${Date.now()}`,
    occurred_at: new Date().toISOString(),
    source: 'k6-load-test',
    alert_name: `HighLatency_${service}`,
    severity,
    labels: {
      env: 'load-test',
      service,
      shard: String(bucket),
    },
    payload: {
      summary: `High latency detected on ${service} shard-${bucket}`,
      description: `Synthetic alert burst iteration ${__ITER} from VU ${__VU}`,
    },
  });

  const response = http.post(`${BASE_URL}/webhooks/v1/alerts`, payload, {
    headers: {
      'Content-Type': 'application/json',
      'X-PulseOps-Api-Key': API_KEY,
    },
  });

  const ok = check(response, {
    'status is 202': (r) => r.status === 202,
  });

  if (ok) {
    acceptedAlerts.add(1);
  }
  acceptanceRate.add(ok);
}
