/**
 * Phase 5 k6 load test for the CloudClinic SWT3 AI agent chain.
 *
 * Endpoint coverage:
 *   - authentication: GET /api/auth/me (JWT verification under load) and the captcha-protected
 *     POST /api/auth/login rejection path; one real successful login is performed in setup() when
 *     LOGIN_CAPTCHA_ID + LOGIN_CAPTCHA are supplied (the captcha is a deliberate security control,
 *     so it cannot be solved automatically).
 *   - Redis-backed catalog hot reads: GET /api/catalog/departments and
 *     GET /api/catalog/schedules/available.
 *   - T4-1 GET/POST AI triage chat, T4-2 prescription assist, T4-3 medical-record assist.
 *
 * The confirmation endpoints are intentionally not blasted here: every confirmation consumes a
 * one-time pendingAction token, so a correct load profile drives the read-only assist endpoints and
 * the smoke script covers the two-phase write chain.
 *
 * Required environment:
 *   BASE_URL            gateway base URL (default http://127.0.0.1:8080)
 *   PATIENT_TOKEN       PATIENT JWT for T4-1
 *   DOCTOR_TOKEN        DOCTOR JWT for T4-2 / T4-3
 *   VISIT_CASE_ID       existing visit case owned by the doctor
 *   AI_MODE             DEGRADED | SPRING_AI (optional; when set every agent response is checked)
 *
 * Optional environment:
 *   LOAD_PROFILE        standard (default) | quick | stress
 *   VUS_GRADIENT        comma separated VU gradient, default 10,30,50,100
 *   VUS                 fixed VU count; overrides VUS_GRADIENT
 *   HOLD_SECONDS        hold duration per gradient step (default 120, quick profile 30)
 *   RAMP_SECONDS        ramp duration between steps (default 30)
 *   LOGIN_CAPTCHA_ID    captchaId of a manually fetched challenge
 *   LOGIN_CAPTCHA       captcha code belonging to LOGIN_CAPTCHA_ID
 *   LOGIN_PROBE_USER    account used for the rejection probe (default patient_demo)
 *
 * Run:
 *   k6 run scripts/perf/swt3-load-test.js
 *   BASE_URL=http://127.0.0.1:8080 AI_MODE=DEGRADED \
 *     PATIENT_TOKEN=... DOCTOR_TOKEN=... VISIT_CASE_ID=123 \
 *     k6 run scripts/perf/swt3-load-test.js
 */

import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';

const BASE_URL = (__ENV.BASE_URL || 'http://127.0.0.1:8080').replace(/\/+$/, '');
const AI_MODE = (__ENV.AI_MODE || '').trim().toUpperCase();
const VISIT_CASE_ID = Number(__ENV.VISIT_CASE_ID || 0);
const PROFILE = (__ENV.LOAD_PROFILE || 'standard').toLowerCase();
const GRADIENT = (__ENV.VUS_GRADIENT || '10,30,50,100')
  .split(',')
  .map((item) => Number(item.trim()))
  .filter((item) => Number.isFinite(item) && item > 0);
const FIXED_VUS = Number(__ENV.VUS || 0);
const HOLD_SECONDS = Number(__ENV.HOLD_SECONDS || (PROFILE === 'quick' ? 30 : 120));
const RAMP_SECONDS = Number(__ENV.RAMP_SECONDS || (PROFILE === 'quick' ? 10 : 30));
const SCRIPT_STARTED_AT = Date.now();

function buildStages() {
  if (FIXED_VUS > 0) {
    return [{ duration: `${HOLD_SECONDS}s`, target: FIXED_VUS }];
  }
  if (GRADIENT.length === 0) {
    throw new Error('VUS_GRADIENT must contain at least one positive number');
  }
  const stages = [];
  let previous = 0;
  for (const target of GRADIENT) {
    stages.push({ duration: `${RAMP_SECONDS}s`, target });
    stages.push({ duration: `${HOLD_SECONDS}s`, target });
    previous = target;
  }
  if (previous > 0) {
    stages.push({ duration: `${RAMP_SECONDS}s`, target: 0 });
  }
  return stages;
}

export const options = {
  scenarios: {
    mixed: {
      executor: 'ramping-vus',
      startVUs: 0,
      stages: buildStages(),
      gracefulRampDown: '10s',
      gracefulStop: '10s',
    },
  },
  summaryTrendStats: ['p(50)', 'p(95)', 'p(99)'],
  thresholds: {
    'auth_me_errors': ['rate<0.01'],
    'catalog_departments_errors': ['rate<0.02'],
    'catalog_schedules_errors': ['rate<0.02'],
    'triage_chat_errors': ['rate<0.05'],
    'prescription_assist_errors': ['rate<0.05'],
    'medical_record_assist_errors': ['rate<0.05'],
  },
};

const metricNames = [
  'auth_login_setup',
  'auth_login_guard',
  'auth_me',
  'catalog_departments',
  'catalog_schedules',
  'triage_chat',
  'prescription_assist',
  'medical_record_assist',
];

const metrics = {};
for (const name of metricNames) {
  metrics[name] = {
    duration: new Trend(`${name}_duration`),
    errors: new Rate(`${name}_errors`),
    count: new Counter(`${name}_count`),
  };
}

function headers(token, withBody) {
  const result = {
    Accept: 'application/json',
    'X-Trace-Id': `perf-${__VU}-${__ITER}-${Date.now()}`,
  };
  if (token) {
    result.Authorization = `Bearer ${token}`;
  }
  if (withBody) {
    result['Content-Type'] = 'application/json';
  }
  return result;
}

function asJson(response) {
  try {
    return response.json();
  } catch (error) {
    return null;
  }
}

function record(name, response, expectedStatus, expectedCode, extraCheck) {
  const entry = metrics[name];
  entry.duration.add(response.timings.duration);
  entry.count.add(1);
  const body = asJson(response);
  const businessCode = body && typeof body.code === 'string' ? body.code : '';
  const statusOk = response.status === expectedStatus;
  const codeOk = businessCode === expectedCode;
  const extraOk = extraCheck ? Boolean(extraCheck(body)) : true;
  entry.errors.add(!(statusOk && codeOk && extraOk));
  check(response, {
    [`${name}: HTTP ${expectedStatus}`]: statusOk,
    [`${name}: code ${expectedCode}`]: codeOk,
    [`${name}: expected payload`]: extraOk,
  });
  return body;
}

function modeOk(body) {
  if (!AI_MODE) {
    return true;
  }
  return body && body.data && body.data.mode === AI_MODE;
}

function loginWithCaptcha(captchaId, captcha) {
  const response = http.post(
    `${BASE_URL}/api/auth/login`,
    JSON.stringify({
      username: __ENV.LOGIN_USERNAME || 'patient_demo',
      password: __ENV.LOGIN_PASSWORD || 'password',
      loginType: 'PATIENT',
      activeRole: 'PATIENT',
      captchaId,
      captcha,
    }),
    { headers: headers('', true), tags: { endpoint: 'auth_login_setup' } },
  );
  return record('auth_login_setup', response, 200, 'SUCCESS', (body) => (
    body && body.data && typeof body.data.accessToken === 'string' && body.data.accessToken.length > 0
  ));
}

export function setup() {
  if (!Number.isFinite(VISIT_CASE_ID) || VISIT_CASE_ID <= 0) {
    throw new Error('VISIT_CASE_ID is required: T4-2/T4-3 need a real visit case owned by the doctor');
  }
  if (AI_MODE && AI_MODE !== 'DEGRADED' && AI_MODE !== 'SPRING_AI') {
    throw new Error('AI_MODE must be DEGRADED or SPRING_AI when set');
  }
  const patientToken = __ENV.PATIENT_TOKEN || __ENV.ACCESS_TOKEN || '';
  const doctorToken = __ENV.DOCTOR_TOKEN || __ENV.ACCESS_TOKEN || '';
  if (!patientToken || !doctorToken) {
    throw new Error('PATIENT_TOKEN and DOCTOR_TOKEN are required; the captcha cannot be solved by k6');
  }

  const mePatient = http.get(`${BASE_URL}/api/auth/me`, {
    headers: headers(patientToken, false),
    tags: { endpoint: 'auth_me' },
  });
  record('auth_me', mePatient, 200, 'SUCCESS', (body) => body && body.data && body.data.activeRole === 'PATIENT');

  const meDoctor = http.get(`${BASE_URL}/api/auth/me`, {
    headers: headers(doctorToken, false),
    tags: { endpoint: 'auth_me' },
  });
  record('auth_me', meDoctor, 200, 'SUCCESS', (body) => body && body.data && body.data.activeRole === 'DOCTOR');

  if (__ENV.LOGIN_CAPTCHA_ID && __ENV.LOGIN_CAPTCHA) {
    loginWithCaptcha(__ENV.LOGIN_CAPTCHA_ID, __ENV.LOGIN_CAPTCHA);
  } else {
    console.warn('LOGIN_CAPTCHA_ID/LOGIN_CAPTCHA not set: the successful login sample is skipped; '
      + 'the captcha rejection path is still measured per iteration.');
  }

  return { patientToken, doctorToken, visitCaseId: VISIT_CASE_ID };
}

export default function (data) {
  // 1. JWT verification path under load.
  record('auth_me', http.get(`${BASE_URL}/api/auth/me`, {
    headers: headers(data.patientToken, false),
    tags: { endpoint: 'auth_me' },
  }), 200, 'SUCCESS', (body) => body && body.data && body.data.activeRole === 'PATIENT');

  // 2. Captcha-protected login guard: a wrong captcha must be rejected with 400 CAPTCHA_INVALID.
  record('auth_login_guard', http.post(
    `${BASE_URL}/api/auth/login`,
    JSON.stringify({
      username: __ENV.LOGIN_PROBE_USER || 'patient_demo',
      password: 'invalid-on-purpose',
      captchaId: 'invalid-captcha-id',
      captcha: '0000',
    }),
    { headers: headers('', true), tags: { endpoint: 'auth_login_guard' } },
  ), 400, 'CAPTCHA_INVALID');

  // 3. Redis-backed catalog hot reads.
  const departments = record('catalog_departments', http.get(
    `${BASE_URL}/api/catalog/departments`,
    { headers: headers(data.patientToken, false), tags: { endpoint: 'catalog_departments' } },
  ), 200, 'SUCCESS');

  record('catalog_schedules', http.get(
    `${BASE_URL}/api/catalog/schedules/available`,
    { headers: headers(data.patientToken, false), tags: { endpoint: 'catalog_schedules' } },
  ), 200, 'SUCCESS');

  const departmentId = departments && departments.data && departments.data.length > 0
    ? departments.data[0].id
    : null;

  // 4. T4-1 triage chat (read-only: no selectedScheduleId, therefore no pending action is issued).
  record('triage_chat', http.post(
    `${BASE_URL}/api/ai/agent/triage/chat`,
    JSON.stringify({
      message: `perf_${__VU}_${__ITER}_${Date.now()} 活动后胸闷，想确认挂哪个科室。`,
      chiefComplaint: `perf_${__VU}_${__ITER} 活动后胸闷`,
      departmentId,
    }),
    { headers: headers(data.patientToken, true), tags: { endpoint: 'triage_chat' } },
  ), 200, 'SUCCESS', (body) => body && body.data
    && body.data.scenario === 'TRIAGE_AGENT'
    && body.data.stage === 'TRIAGE_CHAT'
    && Array.isArray(body.data.toolCalls)
    && modeOk(body));

  // 5. T4-2 prescription assistant.
  record('prescription_assist', http.post(
    `${BASE_URL}/api/ai/agent/prescription/assist`,
    JSON.stringify({ visitCaseId: data.visitCaseId, doctorIntent: `perf_${__VU}_${__ITER} 处方草案压测` }),
    { headers: headers(data.doctorToken, true), tags: { endpoint: 'prescription_assist' } },
  ), 200, 'SUCCESS', (body) => body && body.data
    && body.data.scenario === 'PRESCRIPTION_ASSISTANT'
    && body.data.stage === 'PRESCRIPTION_ASSIST'
    && Array.isArray(body.data.toolCalls)
    && modeOk(body));

  // 6. T4-3 medical-record assistant.
  record('medical_record_assist', http.post(
    `${BASE_URL}/api/ai/agent/medical-record/assist`,
    JSON.stringify({ visitCaseId: data.visitCaseId, clinicalRuleCode: 'OUTPATIENT_FIRST_VISIT' }),
    { headers: headers(data.doctorToken, true), tags: { endpoint: 'medical_record_assist' } },
  ), 200, 'SUCCESS', (body) => body && body.data
    && body.data.scenario === 'MEDICAL_RECORD_ASSISTANT'
    && body.data.stage === 'MEDICAL_RECORD_ASSIST'
    && Array.isArray(body.data.toolCalls)
    && modeOk(body));

  sleep(0.2);
}

function numberOrZero(value) {
  return Number.isFinite(value) ? value : 0;
}

export function handleSummary(data) {
  const elapsedSeconds = Math.max(0.001, (Date.now() - SCRIPT_STARTED_AT) / 1000);
  const lines = [];
  lines.push('# CloudClinic SWT3 k6 load test summary');
  lines.push('');
  lines.push(`- Base URL: ${BASE_URL}`);
  lines.push(`- AI mode: ${AI_MODE || 'ANY (not asserted)'}`);
  lines.push(`- VU gradient: ${FIXED_VUS > 0 ? FIXED_VUS : GRADIENT.join(' -> ')}`);
  lines.push(`- Duration: ${elapsedSeconds.toFixed(1)} s`);
  lines.push('');
  lines.push('| Endpoint | Requests | TPS | P50 (ms) | P95 (ms) | P99 (ms) | Error rate |');
  lines.push('| --- | ---: | ---: | ---: | ---: | ---: | ---: |');

  for (const name of metricNames) {
    const duration = data.metrics[`${name}_duration`];
    const count = data.metrics[`${name}_count`];
    const errors = data.metrics[`${name}_errors`];
    if (!duration || !count) {
      continue;
    }
    const requests = numberOrZero(count.values.count);
    const values = duration.values || {};
    const p50 = numberOrZero(values['p(50)']);
    const p95 = numberOrZero(values['p(95)']);
    const p99 = numberOrZero(values['p(99)']);
    const errorRate = errors && errors.values ? numberOrZero(errors.values.rate) : 0;
    lines.push(`| ${name} | ${requests} | ${(requests / elapsedSeconds).toFixed(2)} | `
      + `${p50.toFixed(1)} | ${p95.toFixed(1)} | ${p99.toFixed(1)} | ${(errorRate * 100).toFixed(2)}% |`);
  }

  lines.push('');
  lines.push('> Note: `auth_login_setup` is a single successful captcha login performed in setup;');
  lines.push('> `auth_login_guard` measures the intentional 400 CAPTCHA_INVALID rejection path.');
  lines.push('> Confirmation endpoints are covered by scripts/smoke-swt3-agents.sh because each token is one-time.');

  return {
    'stdout': `${lines.join('\n')}\n`,
    'deliverables/perf-k6-summary.md': `${lines.join('\n')}\n`,
  };
}