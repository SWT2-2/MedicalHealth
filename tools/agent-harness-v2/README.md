# MedicalHealth Agent Harness V2

## Positioning

`tools/agent-harness-v2` is a static and semistatic evidence harness for repeated MedicalHealth frontend/backend reconnection work. It helps later Agents answer four practical questions before editing business code:

- Which backend endpoints already exist?
- Which frontend API clients, Pinia/store actions, and Vue controls are connected to those endpoints?
- Where does the page appear to show success without reliable backend evidence?
- What business path coverage matrix should be reported after the work?

The harness is not an intelligent Agent and does not make product decisions. It produces evidence, gaps, and risk findings for Agents to use with `docs/1_requirements.md`, `docs/2_design.md`, `docs/3_technical_design.md`, and the actual backend implementation.

## Relationship To The Old Harness

The old `tools/agent-harness` remains untouched and can continue to be used by existing prompts. V2 is added as a separate directory so existing workflows do not break. Existing skills are also preserved; the new skill lives at `tools/agent-skills/medicalhealth-frontend-reconnector-v2/SKILL.md`.

## Why Not Copy The Generalized 1500-Line Version

The generalized worktree version proved useful because it broadened module coverage and added anti-fake-success checks. It also put too much behavior into one CLI file, mixed module rules with generic parsing, and carried duplicated hardcoded checks. V2 keeps the useful ideas:

- reusable guard semantics;
- module-level P0/P1/Info findings;
- cross-module anti-fake-success scanning;
- connection evidence across backend, API, store, and page layers.

V2 removes the main sources of drag:

- no single 1500-line CLI;
- no bulk migration of every module rule at once;
- no product decisions embedded as P0 failures;
- no direct replacement of the old harness.

## Architecture

```text
tools/agent-harness-v2/
  package.json
  README.md
  src/
    cli.mjs
    core/
      gitGuard.mjs
      projectFiles.mjs
      report.mjs
      checkRunner.mjs
      frontendBuild.mjs
      springRouteExtractor.mjs
      frontendApiExtractor.mjs
      vueActionExtractor.mjs
      connectionMatrix.mjs
    modules/
      pharmacy.mjs
      billing.mjs
      admin.mjs
      patient.mjs
      doctor.mjs
      execution.mjs
      fullFlow.mjs
      medicalRecordArchive.mjs
      antiFakeSuccess.mjs
    presets/
      roleWorkflow.mjs
```

`cli.mjs` only parses arguments and dispatches commands. Common scanning and reporting live in `core`. Business rules live in `modules`. The preset registry wires modules into the CLI, so adding a module does not require expanding the CLI with business-specific logic.

## Commands

Run from the repository root:

```bash
node tools/agent-harness-v2/src/cli.mjs list
node tools/agent-harness-v2/src/cli.mjs guard --task agent-harness-v2 --mode parallel
node tools/agent-harness-v2/src/cli.mjs audit --module pharmacy --format markdown
node tools/agent-harness-v2/src/cli.mjs audit --module patient --format markdown
node tools/agent-harness-v2/src/cli.mjs audit --module doctor --format markdown
node tools/agent-harness-v2/src/cli.mjs audit --module execution --format markdown
node tools/agent-harness-v2/src/cli.mjs audit --module fullFlow --format markdown
node tools/agent-harness-v2/src/cli.mjs audit --module medicalRecordArchive --format markdown
node tools/agent-harness-v2/src/cli.mjs verify --module pharmacy --skip-build
node tools/agent-harness-v2/src/cli.mjs verify --module pharmacy --skip-build --fail-on-warn
node tools/agent-harness-v2/src/cli.mjs connection-audit --module pharmacy --format markdown
node tools/agent-harness-v2/src/cli.mjs connection-audit --module fullFlow --format json
node tools/agent-harness-v2/src/cli.mjs connection-audit --module admin --format json
node tools/agent-harness-v2/src/cli.mjs anti-fake --scope frontend --format markdown
node tools/agent-harness-v2/src/cli.mjs anti-fake --scope module --module admin --format markdown
```

## Wave 1 Modules

Wave 1 adds evidence-oriented modules for the first closed-loop repair batch:

- `patient`: patient login/register, AI pre-consultation, self-registration, payment, and patient dashboard artifacts.
- `doctor`: queue/accept, initial record, diagnosis, medical orders, and prescription confirmation.
- `execution`: medical-tech examination/lab task execution plus treatment task execution.
- `medicalRecordArchive` or `medical-record-archive`: AI medical record generation, save, archive checklist, archive command, and archive viewing evidence.
- `fullFlow` or `full-flow`: Wave2 end-to-end static gate across patient registration/payment/queue, doctor visit/record/order, paid execution tasks, execution results, prescription payment/dispensing, and archive/notification visibility.

These modules deliberately default to `P1`/`Info` for incomplete static evidence. They are intended to guide business Agents toward gaps and runtime smoke tests, not to declare unresolved product choices as `P0` failures. Clear high-risk fake-success patterns remain covered by the cross-module `anti-fake` scanner.

## Wave2 Full-Flow Gate

`fullFlow` is a preflight quality gate for the full-flow smoke effort. It is intentionally static/semistatic:

- It scans backend controller routes, frontend API clients, the workflow store, and Vue workspace controls.
- It does not start Docker, create test data, mutate the database, or perform HTTP requests.
- It reports missing static evidence as `P1`/`Info` so unresolved runtime or product decisions stay visible without being hidden to force a clean report.

Recommended smoke consumption pattern:

1. Run `node tools/agent-harness-v2/src/cli.mjs connection-audit --module fullFlow --format json`.
2. Treat each row as a smoke segment manifest: capability name, backend route evidence, frontend API evidence, store/action evidence, and page-control evidence.
3. Abort or mark a smoke segment `not ready` when the row status is `backend missing / needs decision` or missing a required frontend layer.
4. Use runtime smoke only for real Docker state, reversible fixture setup, authenticated HTTP/browser actions, and response assertions.
5. Attach the harness JSON/Markdown output beside smoke results so static readiness gaps are separated from runtime failures.

## Connection Audit Output

`connection-audit` generates a business path matrix with these columns:

- `Capability`: the module capability being assessed.
- `Requirement Evidence`: matching requirement/design text when static search finds it.
- `Backend Endpoint`: Spring controller route evidence from `@RequestMapping`, `@GetMapping`, `@PostMapping`, `@PutMapping`, `@DeleteMapping`, and `@PatchMapping`.
- `Frontend API`: methods extracted from `frontend/src/api/services.ts`.
- `Store/Action`: Pinia/store calls to API clients.
- `Page Control`: Vue page controls and interaction evidence such as `@click`, forms, tables, dialogs, loading, error, and empty states.
- `Status`: connected, missing frontend layers, or `backend missing / needs decision`.
- `Notes`: counts and decision warnings.

JSON output is intended for follow-up scripts. Markdown output is intended for Agent handoff reports.

## Severity Definitions

- `P0`: backend capability exists but frontend API/store/page/control is missing; page likely reports success without backend side effects; or dangerous operation lacks essential protection.
- `P1`: loading, error, empty, refresh, selection, validation, confirmation, or state-refresh evidence is incomplete.
- `Info`: readability, information architecture risk, false-positive candidate, or product decision needed.

Default `audit` and `anti-fake` commands report evidence without blocking. `verify` blocks on P0. `verify --fail-on-warn` also blocks on P1.

## Anti-Fake-Success Scope And Limits

`anti-fake` scans:

- `frontend/src/components/workspaces`
- `frontend/src/views`
- `frontend/src/stores`
- `frontend/src/api/services.ts`

It looks for success messages without nearby awaited API/store evidence, local fake async such as `setTimeout` or `Promise.resolve`, high-risk success wording, dangerous operations without confirmation, mock/placeholder/TODO paths, missing refresh or backend validation, and weak catch/error handling.

Limitations:

- It is static. It cannot prove a real backend mutation succeeded.
- Nearby awaited API evidence can be a false positive if the API is unrelated to the success.
- Store wrappers and helper abstractions may produce false negatives or weak P1 findings.
- Seed data, permissions, and running Docker state still require targeted runtime smoke or E2E verification.

## Recommended Business Agent Workflow

1. Read `AGENTS.md` and the required project docs.
2. Create an independent `meilingluo/<task>` branch and worktree from latest `origin/meilingluo-fix`.
3. Write `docs/instructions/<timestamp>-<task>.md`.
4. Run `guard`.
5. Run `connection-audit` for the target module and save the matrix.
6. Run `anti-fake`.
7. Run module `audit`.
8. Repair evidence-backed gaps:
   - backend endpoint exists but frontend API is missing;
   - API exists but store/page is not connected;
   - page has a control but no real backend side effect;
   - success feedback lacks backend confirmation;
   - loading/error/empty/refresh/selection/validation is incomplete.
9. Run `verify`, frontend build, and targeted smoke where feasible.
10. Report final matrix, remaining P1/Info, unverified reasons, and seed-data gaps.
11. Do not merge, push, or delete branches without user confirmation.

## Adding A Module

1. Create `src/modules/<module>.mjs`.
2. Export a module config with `name`, `label`, `files`, `routeFiles`, `capabilities`, and optional `checks`.
3. Add it to `src/presets/roleWorkflow.mjs`.
4. Keep module rules evidence-oriented. Do not encode unresolved product decisions as P0 failures.
5. Run:

```bash
node tools/agent-harness-v2/src/cli.mjs connection-audit --module <module> --format markdown
node tools/agent-harness-v2/src/cli.mjs audit --module <module> --format markdown
node tools/agent-harness-v2/src/cli.mjs verify --module <module> --skip-build
```

## Calibrating False Positives And False Negatives

When the harness is too noisy, prefer module-level calibration over weakening the core scanners:

- add precise capability keywords;
- mark acceptable direct page API calls with `allowPageDirectApi`;
- downgrade product-decision items to `Info` or `needsDecision`;
- add a targeted text check only when the evidence is stable;
- document known limitations in the module or task instructions.

When the harness misses a real defect, add the smallest reusable scanner improvement in `core`, then add a module capability or check that proves the intended business path.
