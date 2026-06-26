# Docker build and startup runbook for agents

This project is usually operated from WSL, but Docker Desktop runs on Windows. In this environment the Linux `docker` CLI may fail before it talks to the daemon:

```text
Failed to initialize: protocol not available
```

When that happens, do not keep retrying `docker` inside WSL. Use the Windows Docker CLI from WSL.

## Known-good command shape

Run commands from the repository root through `cmd.exe`:

```bash
cmd.exe /c "cd /d E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth && E:\Scoop\shims\docker.cmd info"
cmd.exe /c "cd /d E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth && E:\Scoop\shims\docker.cmd compose ps"
```

If the repo path differs, convert the WSL path to a Windows path first:

```bash
wslpath -w "$PWD"
```

Then use that path after `cd /d`.

## Preflight

1. Check Docker Desktop is reachable:

   ```bash
   cmd.exe /c "cd /d E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth && E:\Scoop\shims\docker.cmd info"
   ```

2. Check Compose renders without missing required env vars:

   ```bash
   cmd.exe /c "cd /d E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth && E:\Scoop\shims\docker.cmd compose config --quiet"
   ```

3. If `.env` is missing, tell the user to create it from `.env.example` and set at least `JWT_SIGNING_SECRET` and `SERVICE_TOKEN_SECRET`.

Do not paste full `docker compose config` output into chat because it expands secrets.

## Build strategy

Prefer targeted builds. Full `--no-cache` builds are expensive because the repo has many Spring Boot services and each service is a Maven build.

Common commands:

```bash
cmd.exe /c "cd /d E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth && E:\Scoop\shims\docker.cmd compose build billing-service"
cmd.exe /c "cd /d E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth && E:\Scoop\shims\docker.cmd compose up -d billing-service"
cmd.exe /c "cd /d E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth && E:\Scoop\shims\docker.cmd compose build frontend"
cmd.exe /c "cd /d E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth && E:\Scoop\shims\docker.cmd compose up -d frontend"
```

Use full build only when base dependencies, shared backend libraries, Dockerfiles, or broad configuration changed:

```bash
cmd.exe /c "cd /d E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth && E:\Scoop\shims\docker.cmd compose build"
cmd.exe /c "cd /d E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth && E:\Scoop\shims\docker.cmd compose up -d"
```

Avoid `--no-cache` unless you are specifically validating a clean-machine build.

## Maven-specific notes

Backend services share `backend-services/Dockerfile`.

Important current behavior:

- The build uses BuildKit cache mount for `/root/.m2`.
- The cache mount uses `sharing=locked` to avoid many service builds downloading into the Maven cache concurrently.
- Maven uses `backend-services/.mvn/docker-settings.xml`, currently configured with an Aliyun Maven Central mirror.
- Maven retry count is raised with `-Dmaven.wagon.http.retryHandler.count=5`.

These settings exist because previous full builds failed on flaky Maven downloads, for example incomplete artifact transfers from Maven Central. Treat Maven download failures as network/cache pressure first, not as Java compile failures.

If a full build fails on a dependency download:

1. Retry the failed service only, without `--no-cache`; the BuildKit Maven cache is probably warmer.
2. If the same artifact repeatedly fails, inspect `backend-services/.mvn/docker-settings.xml` and consider a different mirror.
3. If many services are downloading at once and the network is poor, build services sequentially or set a low Compose parallel limit from Windows:

   ```bash
   cmd.exe /c "cd /d E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth && set COMPOSE_PARALLEL_LIMIT=1 && E:\Scoop\shims\docker.cmd compose build"
   ```

## Do not add a Dockerfile syntax directive casually

The backend Dockerfile deliberately works without:

```dockerfile
# syntax=docker/dockerfile:1.7
```

In this Windows Docker Desktop setup, adding that directive previously made Docker try to resolve the frontend Dockerfile image and fail because `docker-credential-desktop` was not in the Windows PATH. The current Docker Desktop BuildKit accepts the cache mount without the directive, so leave it out unless you also verify the Windows credential helper path.

## Startup and verification

After building:

```bash
cmd.exe /c "cd /d E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth && E:\Scoop\shims\docker.cmd compose up -d"
cmd.exe /c "cd /d E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth && E:\Scoop\shims\docker.cmd compose ps"
```

Do not assume the host ports still match the defaults. In this project, local `.env` or an already-running Compose project may publish the frontend and gateway on non-default host ports.

Before telling the user where to test, verify the actual published ports:

```bash
cmd.exe /c "cd /d E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth && E:\Scoop\shims\docker.cmd compose ps"
docker ps --format "table {{.Names}}\t{{.Ports}}"
```

If the real ports differ from the documented defaults, report the real ports explicitly in the handoff.

Useful logs:

```bash
cmd.exe /c "cd /d E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth && E:\Scoop\shims\docker.cmd compose logs --tail=200 api-gateway"
cmd.exe /c "cd /d E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth && E:\Scoop\shims\docker.cmd compose logs --tail=200 frontend"
cmd.exe /c "cd /d E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth && E:\Scoop\shims\docker.cmd compose logs --tail=200 mysql"
```

Default access points:

- Frontend: `http://localhost:5173`
- API gateway health: `http://localhost:8080/actuator/health`
- API docs: `http://localhost:8080/doc.html`

## Hot-reload assessment

Do not try to make the existing production images hot-reload by only bind-mounting source files. The current backend runtime image runs a packaged jar, and the current frontend runtime image is Nginx serving built static files. Source bind mounts alone will not be picked up.

A separate development Compose profile can be added later:

- Frontend: run `npm run dev -- --host 0.0.0.0` in a Node container with the `frontend` directory bind-mounted and `node_modules` in a named volume.
- Backend: run selected services with Maven/Spring Boot from bind-mounted source plus a named Maven cache volume. Changes still require recompilation/restart, but Spring Boot DevTools can reduce restart friction.

Keep production Compose image-based and immutable. Use hot reload only for local development.
