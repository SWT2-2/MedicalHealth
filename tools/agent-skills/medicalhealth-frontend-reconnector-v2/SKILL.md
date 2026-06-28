---
name: medicalhealth-frontend-reconnector-v2
description: Use the MedicalHealth agent-harness-v2 to audit and repair frontend/backend role workflow connections, generate business path coverage matrices, and guard against fake success without making unresolved product decisions.
---

# MedicalHealth Frontend Reconnector V2

## Purpose

Use this skill when a MedicalHealth Agent needs to connect backend capabilities to frontend API clients, stores, and Vue controls, or when the task asks to identify fake success and report business path coverage. The harness is a checker and evidence generator, not an autonomous product designer.

Harness findings are evidence, not final product decisions. For admin, AI, RAG, permissions, and other critical flows, base decisions on `docs/1_requirements.md`, `docs/2_design.md`, `docs/3_technical_design.md`, and actual backend implementation. If the backend does not provide a capability, report `backend missing / needs decision`; do not hide the gap with frontend mock success.

Reference checklists for anti-fake success, role closure, and repeated failure patterns live in:

- `tools/agent-skills/medicalhealth-frontend-reconnector-v2/references/anti-fake-success-checklist.md`
- `tools/agent-skills/medicalhealth-frontend-reconnector-v2/references/role-closure-checklist.md`
- `tools/agent-skills/medicalhealth-frontend-reconnector-v2/references/failure-patterns.md`

## Required Start

1. Read `AGENTS.md`.
2. Read:
   - `docs/docker-build-runbook-for-agents.md`
   - `docs/instructions-writing-standard.md`
   - `docs/meilingluo-development-management.md`
3. Run:

```bash
git status --short --branch
git branch --show-current
git fetch origin
```

4. Create a separate worktree and branch from latest `origin/meilingluo-fix`:

```bash
git worktree add ../SWT2-2-MedicalHealth-<task> -b meilingluo/<task> origin/meilingluo-fix
```

5. Write `docs/instructions/<timestamp>-<task>.md` before reading or editing business code.
6. Do not develop on `main` or `meilingluo-fix`.
7. Do not push, merge, or delete branches without user confirmation.

## Harness Loop

Run from the repository root of the task worktree.

1. Guard the worktree:

```bash
node tools/agent-harness-v2/src/cli.mjs guard --task <task> --mode single
```

Use `--mode parallel` when the task is part of multi-Agent or multi-worktree development.

2. Generate the connection matrix first:

```bash
node tools/agent-harness-v2/src/cli.mjs connection-audit --module <module> --format markdown
```

3. Run anti-fake scanning:

```bash
node tools/agent-harness-v2/src/cli.mjs anti-fake --scope module --module <module> --format markdown
node tools/agent-harness-v2/src/cli.mjs anti-fake --scope frontend --format markdown
```

4. Run module audit:

```bash
node tools/agent-harness-v2/src/cli.mjs audit --module <module> --format markdown
```

5. Repair according to the matrix:
   - backend endpoint exists but frontend API is missing;
   - API exists but store/page is not connected;
   - page has a button/control but no real backend side effect;
   - success feedback lacks backend confirmation;
   - loading/error/empty/refresh/selection/validation is incomplete.

6. Verify:

```bash
node tools/agent-harness-v2/src/cli.mjs verify --module <module> --skip-build
node tools/agent-harness-v2/src/cli.mjs verify --module <module> --fail-on-warn
```

Use `--skip-build` when build cost or environment state is not appropriate for the current pass. When changing frontend code, still run the real frontend build unless blocked and report the reason.

## Reading Results

- `P0`: real workflow break, likely fake success, missing frontend layer for existing backend capability, or unsafe command evidence.
- `P1`: weak loading/error/empty/refresh/selection/validation/confirmation evidence.
- `Info`: manual review, information architecture concern, product decision, or expected false-positive candidate.

Default audit commands should not over-block. `verify` blocks P0. `verify --fail-on-warn` blocks P1.

## Product Decision Boundaries

For the administrator module, do not let the harness decide:

- whether to keep a full-process overview;
- whether to keep execution-position concepts;
- how the role authorization model should be designed;
- whether knowledge import must connect to the real RAG pipeline.

Record these as `needs-decision` or audit findings, then ask for or cite product/design evidence.

## Final Handoff Requirements

Report:

- final connection matrix;
- fixed P0 items;
- remaining P1 and Info items;
- verification commands and results;
- reasons anything could not be verified;
- whether missing seed data prevented complete E2E;
- whether backend capability is missing and needs a decision.

Do not merge back to `meilingluo-fix`, push, or delete the branch unless the user explicitly confirms.
