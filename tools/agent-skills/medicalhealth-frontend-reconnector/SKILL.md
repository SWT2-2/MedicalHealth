---
name: medicalhealth-frontend-reconnector
description: Audit and repair MedicalHealth frontend role workflows by reconnecting requirements, backend controllers, frontend API clients, Pinia stores, routes, and workspace pages. Use when Codex is asked to fix missing or non-interactive MedicalHealth frontend features, complete a role workspace such as pharmacy/cashier/doctor/patient/medical-tech, run the agent harness, or turn a requirements item into an end-to-end usable workflow.
---

# MedicalHealth Frontend Reconnector

## Overview

Use this skill to make a role workspace demonstrably usable instead of fixing one reported button at a time. The expected loop is: audit the role workflow with the harness, repair the smallest coherent set of frontend/backend contract gaps, verify with the harness and build, then record workflow-level lessons.

## Operating Loop

1. Read the project `AGENTS.md` and the project guidance it points to.
2. Confirm the target role workflow, for example `pharmacy`.
3. Before editing, run the workflow guard after creating or checking out the feature branch:

```bash
node tools/agent-harness/src/cli.mjs guard --task pharmacy-closed-loop --mode single
```

Use `--mode parallel` when multiple Agents or multiple modules are being developed at the same time. In parallel mode, do not develop inside the main `SWT2-2-MedicalHealth` directory; create a separate `git worktree add` directory first.

4. Run the harness before editing role workflow files:

```bash
node tools/agent-harness/src/cli.mjs audit --module pharmacy
```

5. Use the report as a work queue. Do not begin from manual page clicking unless the harness cannot inspect the target.
6. Reconnect these layers in order:
   - Requirement and role responsibility.
   - Backend controller routes and DTOs.
   - `frontend/src/api/services.ts`.
   - `frontend/src/types.ts`.
   - Pinia store state/actions.
   - Workspace component controls, loading, error, empty, and success states.
   - Menu/route entry.
7. Prefer existing backend contracts over inventing duplicate endpoints.
8. After edits, run:

```bash
node tools/agent-harness/src/cli.mjs verify --module pharmacy
```

9. If verification fails, fix the root cause before asking the user to manually test.
10. After closing any role workflow, run the generic anti-fake-success guard when the change touches user-facing actions, success feedback, admin tools, billing, pharmacy, medical record archive, AI, or ops workflows:

```bash
node tools/agent-harness/src/cli.mjs audit --module anti-fake-success
node tools/agent-harness/src/cli.mjs verify --module anti-fake-success --fail-on-warn
```

This harness is static/semistatic and does not start Docker or run the frontend build. It is intended to catch obvious fake success, mock results presented as real outcomes, missing backend side effects, not-ready capabilities that still show success, dangerous actions without confirmation, and weak error handling around success paths.

## Harness Commands

Run from the repository root.

```bash
node tools/agent-harness/src/cli.mjs list
node tools/agent-harness/src/cli.mjs guard --task pharmacy-closed-loop --mode single
node tools/agent-harness/src/cli.mjs guard --task pharmacy-closed-loop --mode parallel
node tools/agent-harness/src/cli.mjs audit --module pharmacy
node tools/agent-harness/src/cli.mjs audit --module pharmacy --format json
node tools/agent-harness/src/cli.mjs verify --module pharmacy
node tools/agent-harness/src/cli.mjs verify --module pharmacy --skip-build
node tools/agent-harness/src/cli.mjs verify --module pharmacy --fail-on-warn
node tools/agent-harness/src/cli.mjs audit --module anti-fake-success
node tools/agent-harness/src/cli.mjs audit --module anti-fake-success --format json
node tools/agent-harness/src/cli.mjs verify --module anti-fake-success --fail-on-warn
```

`guard` prevents protected-branch edits and enforces separate worktrees in parallel mode. `audit` reports missing workflow connections and exits successfully unless `--strict` is passed. `verify` fails on P0 failures, prints a warning when P1 warnings remain, and then runs `npm run build` in `frontend` unless `--skip-build` is passed. Use `--fail-on-warn` only when the task goal is full role closure, not just P0 safety.

`anti-fake-success` is a static guard, so its `verify` path does not run `npm run build`. Its findings should be read as workflow risk: P0 means a high-risk success likely lacks a real API side effect or uses local simulation; P1 means a human should inspect confirmation, error handling, or refresh/validation evidence.

## Report Interpretation

- `fail`: Required P0 workflow connection is absent or likely non-functional.
- `warn`: P1 capability, weak evidence, or incomplete interaction state.
- `pass`: Expected evidence was found.

Fix all P0 failures before widening scope. Warnings can remain only when they are explicitly outside the current role closure; use `verify --fail-on-warn` when warnings should block completion.

## Recording Lessons

Use `references/failure-patterns.md` only for skill and harness workflow lessons, for example:

- The agent skipped audit and overfit to one visible page symptom.
- The harness produced a false positive because it searched for a route string too broadly.
- Verify required seed data but preflight did not check it.

Use the project notes section in the same file sparingly for high-repeat implementation lessons. Keep entries short and actionable.

## References

- Read `references/role-closure-checklist.md` before working on a new role workflow.
- Read `references/failure-patterns.md` when verification fails in a way that looks procedural rather than purely project-specific.
- Read `references/anti-fake-success-checklist.md` before adding success feedback to admin, billing, pharmacy, doctor archive, AI, ops, or patient-facing workflows.
