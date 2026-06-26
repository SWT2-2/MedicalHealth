# Failure Patterns

This file is for concise lessons that improve the skill or harness. Keep entries short.

## Skill and harness workflow lessons

- Initial rule: run harness audit before editing; otherwise agents tend to repair only the visible symptom and miss API/store/menu gaps.
- Initial rule: separate audit mode from verify mode; audit should reveal gaps without requiring a live server or seed data.
- Initial rule: verify mode may require runtime data, so it must make preflight requirements explicit instead of silently passing.
- 2026-06-26: verify build must preflight Node.js version and try the repo user's nvm default Node before invoking Vite; otherwise agents may chase a Vite stack trace instead of the environment mismatch.
- 2026-06-26: verify must distinguish P0-safe from full closure; default verify may pass with P1 warnings, while `--fail-on-warn` should be used when warnings must block completion.
- 2026-06-26: prompts saying "create or confirm current feature branch" are ambiguous; require `guard --task <task> --mode parallel` for multi-Agent work so protected branches and main-directory development fail before edits.
- 2026-06-26: role workflow closure must not end with fake success. If a button is not connected to a real backend command, mark it disabled/not ready or show a warning/error; do not show success after local-only state changes, mock data, `setTimeout`, `Promise.resolve`, `Math.random`, or `Date.now` business IDs.
- 2026-06-26: admin, AI, ops, billing, pharmacy, archive, and permission actions need stronger evidence before success: awaited API/workflow command, returned-state validation or refresh, error handling, and confirmation/reason capture for dangerous operations.

## High-repeat project implementation lessons

- Initial note: prefer existing backend controller routes and DTOs before adding compatibility endpoints.
- Initial note: do not replace missing backend-driven workflow data with static frontend mock data unless the requirement explicitly allows a simulated fallback.
