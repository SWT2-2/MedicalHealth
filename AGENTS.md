# Project Instructions for Codex Agents

## Required pre-read

Before making changes, running Docker builds, or writing project instructions, read these files first:

- `docs/docker-build-runbook-for-agents.md`
- `docs/instructions-writing-standard.md`
- `docs/meilingluo-development-management.md`

Windows path equivalents:

- `E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth\docs\docker-build-runbook-for-agents.md`
- `E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth\docs\instructions-writing-standard.md`
- `E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth\docs\meilingluo-development-management.md`

Treat those documents as project-level operating guidance. If they conflict with direct user instructions in the current conversation, follow the user's latest instruction and mention the conflict.

## Required execution order

Agents working in this repository must follow this order:

1. Read the three required pre-read documents above before code changes, Docker actions, or writing task guidance.
2. Run `git status --short --branch`, `git branch --show-current`, and `git fetch origin`.
3. Create or update a task record under `docs/instructions` exactly as required by `instructions-writing-standard.md`.
4. Only then start reading code, editing files, building containers, or running verification.

Do not skip the referenced documents and rely on this file alone. This file is only the entrypoint; the detailed workflow rules live in those referenced documents.

## Non-optional workflow rules from referenced docs

The following rules are mandatory because they come from the referenced project docs:

- Branch and worktree lifecycle follows `docs/meilingluo-development-management.md`.
- Docker build and runtime verification follows `docs/docker-build-runbook-for-agents.md`.
- Task instruction files and execution records follow `docs/instructions-writing-standard.md`.

In practice, this means:

- Do not touch `main` unless the user explicitly requires it.
- Treat `meilingluo-fix` as the personal integration branch.
- Create new task branches from the latest `origin/meilingluo-fix` using the `meilingluo/<task-name>` pattern.
- Before merging a feature branch back, fetch origin and verify whether `origin/meilingluo-fix` has advanced. If it has, bring those changes into the feature branch and re-verify before merge-back.
- Split commits by independent logical boundaries. Do not mechanically force multiple commits when one atomic fix plus its regression test belongs together.
- If the local `meilingluo-fix` worktree has unrelated uncommitted changes, use a clean temporary integration worktree to merge and push, rather than merging inside the dirty worktree.
- Worktree recycle and branch deletion are separate actions. If only the workspace should be recycled, remove the worktree, keep the branch, and run `git worktree prune`.
- Prefer targeted Docker rebuilds. Do not default to full rebuilds or `--no-cache`.
- Before telling the user where to test, verify the actual published host ports from the running Compose project instead of assuming the documented defaults are still true.

## Project overview

This repository is `SWT2-2-MedicalHealth`, a MedicalHealth CloudClinic application.

Main components:

- `backend-services/`: Spring Boot 3 multi-module backend services, including auth, catalog, patient, registration, outpatient, medical tech, treatment, prescription, billing, pharmacy, medical record, AI, notification, ops, API gateway, and shared libraries.
- `frontend/`: Vue 3 frontend built with Vite, TypeScript, Pinia, Vue Router, Element Plus, and Nginx for the production image.
- `docker-compose.yml`: root Compose entrypoint that extends backend service definitions and adds the frontend service.
- `backend-services/docker-compose.yml`: backend service, MySQL, network, environment, and service build definitions.
- `docs/`: in-repository product, design, deployment, and agent workflow docs.

Default runtime endpoints:

- Frontend: `http://localhost:5173`
- API gateway: `http://localhost:8080`
- API docs: `http://localhost:8080/doc.html`
- MySQL: `127.0.0.1:3306` by default

These are defaults, not guarantees. Agents must verify the real published ports from the active Docker Compose project before handoff.

## Docker and WSL notes

In the user's WSL environment, the Linux `docker` CLI may fail with:

```text
Failed to initialize: protocol not available
```

Do not repeatedly retry the broken WSL Docker CLI. Use the Windows Docker Desktop CLI through `cmd.exe`, following `docs/docker-build-runbook-for-agents.md`.

Prefer targeted service rebuilds over full `--no-cache` builds. Full builds are expensive because backend services are Maven builds and dependency downloads can be slow or flaky.

## Repository hygiene

- Keep ad hoc scratch notes outside this repository unless the user explicitly asks to place them here.
- Do not commit real secrets. `.env` files are local and must remain uncommitted.
- Avoid destructive git commands unless the user explicitly asks for them.
- Preserve unrelated user changes in the working tree.
