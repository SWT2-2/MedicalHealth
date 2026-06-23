# Deployment Guide

## Scope

This guide describes the current delivery deployment for the smart outpatient platform. The deployable set is:

- 14 Spring Boot domain/platform services.
- 1 Spring Cloud Gateway entry point.
- 1 Vue 3 frontend served by Nginx.
- MySQL 8.4 with one schema per service.
- Redis 7 as the cache/vector-store boundary for AI extension work.

The Compose stack is intended for local acceptance and defense. It builds service jars from source and is not a production hardening baseline.

## Prerequisites

- Docker with Compose v2.
- Default local ports `8080`, `3306`, `6379`, `8101-8114`, and `5173` are used when no override is set.
- Local overrides should be kept in the untracked project-root `.env` file. Change external ports there first if the host has conflicts:
  - `MYSQL_PORT=3306`
  - `REDIS_PORT=6379`
  - `API_GATEWAY_PORT=8080`
  - `FRONTEND_PORT=5173`
  - `VITE_API_BASE_URL=` for Docker frontend through Nginx gateway proxy, or `http://localhost:$API_GATEWAY_PORT` for direct Vite API calls.
- `DEEPSEEK_API_KEY` is required by `ai-service` and must come from the current shell environment. Do not commit it to source, scripts, docs, reports, or `.env`.
- At least 8 CPU cores and 12 GB free memory when starting the full stack.
- Java 17 and Maven 3.9.x when running backend services outside Docker.
- Node 22 and npm when running the frontend outside Docker.
- If Docker Desktop credential config is not available inside code-server, use `DOCKER_CONFIG=/tmp/cloudclinic-docker-config`. Do not modify `~/.docker/config.json` unless you intentionally manage Docker credentials there.

## Build Model

Backend services share one Dockerfile:

```text
docker/backend-service.Dockerfile
```

Each backend image uses `maven:3.9.9-eclipse-temurin-17` to build the requested Maven module with `-DskipTests`, then runs the packaged jar on `eclipse-temurin:17-jre`.

The frontend image uses:

```text
frontend/Dockerfile
```

It runs `npm ci`, `npm run build`, and serves `dist/` through `nginx:1.27-alpine`.

## Start Full Stack

The full stack is resource-heavy because every backend image packages a prebuilt service jar from `backend-services/*/target`. Build the Maven modules first, then start Compose:

```bash
cd backend-services
mvn -DskipTests package
cd ..
test -n "$DEEPSEEK_API_KEY"
docker compose up -d --build
```

For constrained machines, keep these JVM settings in `.env`:

```bash
SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=3
SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE=0
SPRING_DATASOURCE_HIKARI_IDLE_TIMEOUT=30000
SERVER_TOMCAT_THREADS_MAX=24
SERVER_TOMCAT_THREADS_MIN_SPARE=2
JAVA_OPTS=-Xms64m -Xmx224m -XX:MaxMetaspaceSize=160m -XX:+ExitOnOutOfMemoryError
```

Useful URLs:

| Component | URL |
|-----------|-----|
| Frontend | `http://localhost:${FRONTEND_PORT:-5173}` |
| Gateway | `http://localhost:${API_GATEWAY_PORT:-8080}` |
| Gateway health | `http://localhost:${API_GATEWAY_PORT:-8080}/actuator/health` |
| Aggregated OpenAPI UI | `http://localhost:${API_GATEWAY_PORT:-8080}/doc.html` |
| Aggregated OpenAPI JSON | `http://localhost:${API_GATEWAY_PORT:-8080}/v3/api-docs` |
| MySQL | `localhost:${MYSQL_PORT:-3306}`, user `root`, password `root` |
| Redis | `localhost:${REDIS_PORT:-6379}` |

Every backend service also exposes `/actuator/health` on its service port.

## Service Ports

| Service | Port | Compose schema / dependency boundary |
|---------|------|--------------------------------------|
| api-gateway | 8080 | Routes HTTP, SSE, WebSocket; no service schema |
| auth-service | 8101 | `his_auth` |
| catalog-service | 8102 | `his_catalog`; calls auth internally |
| patient-service | 8103 | `his_patient`; calls auth, catalog, AI |
| registration-service | 8104 | `his_registration`; calls billing, patient |
| outpatient-service | 8105 | `his_outpatient` |
| medical-tech-service | 8106 | `his_medical_tech` |
| treatment-service | 8107 | `his_treatment` |
| prescription-service | 8108 | `his_prescription` |
| billing-service | 8109 | `his_billing` |
| pharmacy-service | 8110 | `his_pharmacy` |
| medical-record-service | 8111 | `his_medical_record` |
| ai-service | 8112 | `his_ai`; Redis host/port configured |
| notification-service | 8113 | `his_notification`; WebSocket endpoint |
| ops-service | 8114 | `his_ops` |

## Configuration Boundary

- JWT signing material is shared by gateway and services through `JWT_SIGNING_SECRET` / `CLOUDCLINIC_JWT_SIGNING_SECRET`.
- Internal service calls use `SERVICE_TOKEN_SECRET` / `CLOUDCLINIC_SERVICE_TOKEN_SECRET`.
- MySQL schemas are created through datasource URLs with `createDatabaseIfNotExist=true`.
- Gateway public paths are limited to health, OpenAPI assets, staff login/refresh, and patient login/register.
- Gateway supports long-lived AI SSE through `/api/ai/stream-sessions/{id}/events`.
- Gateway proxies notification WebSocket traffic through `/ws/notifications`.
- AI RAG metadata is persisted in MySQL. Redis is present as an extension/cache boundary.

## Acceptance Commands

### Staged Live Acceptance

Live acceptance can run against the already running full stack or start only the services required by each stage. Scripts load `.env`, auto-detect the gateway URL, and write evidence to `/tmp/medicalhealth-acceptance` by default:

```bash
OUT_DIR=/tmp/medicalhealth-acceptance MODE=live STRICT_LIVE=1 ./scripts/p0_acceptance.sh
OUT_DIR=/tmp/medicalhealth-acceptance ./scripts/full_flow_acceptance.sh
OUT_DIR=/tmp/medicalhealth-acceptance ./scripts/gap10_deployment_docs_acceptance.sh
OUT_DIR=/tmp/medicalhealth-acceptance ./scripts/gap11_delivery_materials_acceptance.sh
```

The staged orchestrator is useful on low-memory hosts:

```bash
OUT_DIR=/tmp/medicalhealth-acceptance STRICT_LIVE=1 ./scripts/system_staged_acceptance.sh
```

Browser E2E can reuse the Docker frontend or start Vite. To hit the already running frontend:

```bash
PLAYWRIGHT_BASE_URL=http://localhost:${FRONTEND_PORT:-5173} npm --prefix frontend run e2e
```

For frontend development mode, stop the Docker frontend and run Vite with a gateway proxy target:

```bash
docker compose stop frontend
cd frontend
VITE_DEV_PROXY_TARGET=http://localhost:${API_GATEWAY_PORT:-8080} npm run dev -- --host 0.0.0.0 --port 15173
```

Application containers may show `Exited (137)` after a staged run. In that workflow the stage intentionally stops services to release memory; it is not a failure by itself. Confirm MySQL and Redis remain healthy with:

```bash
docker compose ps -a
```

Offline material generation:

```bash
OUT_DIR=/tmp/medicalhealth-demo ./scripts/demo_story.sh
```

Strict live acceptance:

```bash
OUT_DIR=/tmp/medicalhealth-acceptance MODE=live STRICT_LIVE=1 ./scripts/p0_acceptance.sh
OUT_DIR=/tmp/medicalhealth-acceptance MODE=live ./scripts/full_flow_acceptance.sh
OUT_DIR=/tmp/medicalhealth-exceptions ./scripts/exception_scenarios.sh
```

Live scripts use the gateway at `GATEWAY_URL` and exit non-zero when tokens, IDs, generated downstream tasks, notification boundaries, or AI stream assertions are missing.

## Local Source Checks

Backend:

```bash
cd backend-services
mvn test
```

Frontend:

```bash
cd frontend
npm ci
npm run build
npm test
```

## Startup Checks

- The repository should not track generated `target/`, `dist/`, `build/`, or `node_modules/` output.
- Verify all Flyway versions are unique per service before a strict live startup.
- Generated reports, screenshots, Playwright HTML reports, and API transcripts should stay under `/tmp` for local validation and should not be committed.
