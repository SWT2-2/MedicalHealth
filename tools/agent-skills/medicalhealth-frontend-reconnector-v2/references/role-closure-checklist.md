# Role Closure Checklist

Use this checklist after running the harness and before editing.

## P0 closure

- Role menu entries exist and route to a workspace component.
- The workspace uses real API clients, not only static demo data.
- API client methods cover the backend P0 controller routes.
- Typed frontend models exist for primary response objects.
- Store actions load data, perform commands, refresh after commands, and expose loading/error feedback either directly or through shared helpers.
- Page controls call store/API actions and show empty, loading, error, and success states.
- A successful action changes backend state and the next role or patient-facing read model can observe the result.
- `npm run build` passes after changes.

## Repair order

1. Confirm backend route and DTO names.
2. Add or correct frontend API methods.
3. Add or correct TypeScript types.
4. Add store state/actions and normalize response shapes.
5. Connect page controls and state presentation.
6. Run harness verify and frontend build.

## Scope control

Do not expand from one role workflow into unrelated modules unless the workflow cannot be demonstrated without that dependency. Prefer a small coherent closure over a broad partial sweep.
