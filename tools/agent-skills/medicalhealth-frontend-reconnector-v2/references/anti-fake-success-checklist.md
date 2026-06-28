# Anti Fake Success Checklist

Use this checklist before adding or changing success feedback in a MedicalHealth frontend role workflow.

## Required Evidence Before Success

- The handler awaits a real API client or workflow/store action.
- The command has a backend side effect or reads a backend-generated result.
- The handler refreshes the affected list/detail or validates the returned status before success.
- Failure is surfaced through try/catch, `.catch`, the shared store run path, request handling, or `ElMessage.error`.
- If the capability is not connected yet, the UI is disabled or shows a warning/error instead of success.

## Never Present As Real Success

- `setTimeout` followed by `ElMessage.success`.
- `Promise.resolve` followed by success.
- `Math.random()` or `Date.now()` generated business IDs used as completed records.
- Local-only `rows.push`, `count++`, or `total++` mutations pretending to create backend records.
- Mock/demo/sample/TODO data shown in a real operation path.

## High-Risk Actions

Require API evidence, refresh or returned-state validation, and an explicit confirmation or reason/remark when destructive or irreversible:

- Knowledge base import, vector index, embedding jobs, RAG retrieval.
- Prompt publish or rollback.
- AI schedule generation and application.
- Ops replay or skip.
- Payment, refund, invoice, and daily settlement.
- Dispense and return medicine.
- Medical record archive.
- Permission changes, account binding, staff disable.

## Harness Commands

Run from the repository root after role workflow edits:

```bash
node tools/agent-harness-v2/src/cli.mjs anti-fake --scope frontend --format markdown
node tools/agent-harness-v2/src/cli.mjs audit --module antiFakeSuccess --format json
node tools/agent-harness-v2/src/cli.mjs verify --module antiFakeSuccess --fail-on-warn
```

`antiFakeSuccess` is a static/semistatic guard. It does not start Docker and does not run the frontend build.
