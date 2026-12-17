// L15 load test (yours, EXERCISE step 3). Run:  docker run --rm -i -e BASE_URL=http://host.docker.internal:8095 grafana/k6:2.4.0 run - < labs/L15-performance/k6/statement.js
import http from 'k6/http';
import { check } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8095';
const ACCOUNTS = ['ACC-000001', 'ACC-000002', 'ACC-000003', 'ACC-000048', 'ACC-000051'];

// TODO(L15): an OPEN model: a scenario with the constant-arrival-rate executor, at least 300 iterations/s for at
// least 20 s (enough preAllocatedVUs / maxVUs), and thresholds:
//   http_req_duration p(95) < 500 ms (or stricter), http_req_failed rate < 1 %, checks rate > 99 %
export const options = {};

export default function () {
  // TODO(L15): GET ${BASE_URL}/api/v1/accounts/<a random account from ACCOUNTS>/statement, tagged name:statement,
  // and check the status is 200 and the body has count 20.
}
