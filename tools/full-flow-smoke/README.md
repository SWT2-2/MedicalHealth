# Wave2 Full-Flow Smoke

Runtime smoke harness for the Wave2 MVP chain. The tool sends real HTTP requests through the gateway and writes JSON/Markdown evidence reports matching `docs/instructions/20260627-wave2-full-flow/evidence-report-format.md`.

## MVP Scope

- Record actual gateway/frontend URLs and ports.
- Check gateway health/reachability.
- Register and log in a run-scoped patient.
- Try triage when enabled; if unavailable, record `skipped` or `needs-decision`.
- Query available schedules.
- Create a registration.
- Query and pay the registration bill.
- Query/call/accept the queue ticket.
- Query `visitCaseId` by `registrationId`.
- Write evidence report JSON and Markdown.

The MVP does not implement orders, prescriptions, pharmacy, or archive flow.

## Commands

```bash
node tools/full-flow-smoke/src/cli.mjs --dry-run --gateway http://localhost:8080 --frontend http://localhost:5173
node tools/full-flow-smoke/src/cli.mjs --mode mvp --gateway http://localhost:<real-gateway-port> --frontend http://localhost:<real-frontend-port>
node tools/full-flow-smoke/src/cli.mjs --mode extended --dry-run --gateway http://localhost:<real-gateway-port> --frontend http://localhost:<real-frontend-port>
```

Before a real run, confirm actual Compose ports with the project Docker runbook. Do not assume defaults.

Useful options:

- `--report-dir reports/full-flow-smoke`
- `--run-id wave2-full-flow-YYYYMMDD-HHMMSS-xxxxxx`
- `--patient-password <password>`
- `--doctor-user doctor_demo --doctor-password <password>`
- `--lab-user lab_doctor_demo --lab-password <password>`
- `--exam-user exam_doctor_demo --exam-password <password>`
- `--pharmacy-user pharmacy_demo --pharmacy-password <password>`
- `--treatment-user treatment_demo --treatment-password <password>`
- `--triage optional|skip|required`
- `--fail-on-skip`

Passwords can also come from `SMOKE_PATIENT_PASSWORD`, `SMOKE_DOCTOR_PASSWORD`, `SMOKE_LAB_PASSWORD`, `SMOKE_EXAM_PASSWORD`, `SMOKE_PHARMACY_PASSWORD`, `SMOKE_TREATMENT_PASSWORD`, or `SMOKE_DEFAULT_PASSWORD`.

## Extended Preparation

`--mode extended --dry-run` emits the planned post-MVP steps without claiming runtime success:

- save initial consultation and diagnosis
- confirm medical orders
- pay medical order bills
- complete medical-tech task and final result
- confirm and pay a treatment order
- complete treatment task and execution record
- probe doctor-visible execution results

Running `--mode extended` without `--dry-run` currently executes Extended-A through Extended-E:

- initial consultation, diagnosis, one medical order, and medical-order bill visibility
- medical-order bill payment
- billing-to-medical-tech task creation
- LAB_TEST sample collection, accept/start, completion, final result
- doctor-visible medical-tech visit result query
- prescription draft, AI review, confirmation, and prescription bill payment
- billing-to-prescription-to-pharmacy event chain
- pharmacy prepare/dispense and patient-visible dispensed order query
- treatment order confirmation and bill payment
- billing-to-treatment task creation
- treatment accept/start/complete, execution record creation, and patient-visible completed task query
- confirmed medical record creation
- case archive readiness check, archive, and archived medical-record query
