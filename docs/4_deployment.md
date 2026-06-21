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
- The current constrained acceptance profile uses fixed public ports:
  - `MYSQL_PORT=13306`
  - `REDIS_PORT=16379`
  - `API_GATEWAY_PORT=18080`
  - `FRONTEND_PORT=15173`
  - `VITE_API_BASE_URL=http://localhost:18080`
- At least 8 CPU cores and 12 GB free memory when starting the full stack.
- Java 17 and Maven 3.9.x when running backend services outside Docker.
- Node 22 and npm when running the frontend outside Docker.
- Docker CLI commands for this project must use `DOCKER_CONFIG=/tmp/cloudclinic-docker-config`. Do not modify `~/.docker/config.json`.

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

The full stack is resource-heavy and is not required for staged acceptance. When a full local stack is explicitly needed under the constrained profile, export the fixed ports and JVM limits first:

```bash
export DOCKER_CONFIG=/tmp/cloudclinic-docker-config
export MYSQL_PORT=13306
export REDIS_PORT=16379
export API_GATEWAY_PORT=18080
export FRONTEND_PORT=15173
export VITE_API_BASE_URL=http://localhost:18080
export JAVA_OPTS='-Xms32m -Xmx144m -XX:MaxMetaspaceSize=112m -XX:ReservedCodeCacheSize=32m -Xss256k -XX:ActiveProcessorCount=1 -XX:+ExitOnOutOfMemoryError'
```

```bash
docker compose up -d mysql redis
docker compose up -d auth-service catalog-service patient-service registration-service billing-service
docker compose up -d outpatient-service medical-tech-service treatment-service prescription-service
docker compose up -d pharmacy-service medical-record-service ai-service notification-service ops-service
docker compose up -d api-gateway frontend
```

Useful URLs:

| Component | URL |
|-----------|-----|
| Frontend | http://localhost:5173 |
| Gateway | http://localhost:8080 |
| Gateway health | http://localhost:8080/actuator/health |
| Aggregated OpenAPI UI | http://localhost:8080/doc.html |
| Aggregated OpenAPI JSON | http://localhost:8080/v3/api-docs |
| MySQL | `localhost:3306`, user `root`, password `root` |
| Redis | `localhost:6379` |

Constrained acceptance URLs:

| Component | URL |
|-----------|-----|
| Frontend | http://localhost:15173 |
| Gateway | http://localhost:18080 |
| Gateway health | http://localhost:18080/actuator/health |
| Aggregated OpenAPI UI | http://localhost:18080/doc.html |
| Aggregated OpenAPI JSON | http://localhost:18080/v3/api-docs |
| MySQL | `localhost:13306`, user `root`, password `root` |
| Redis | `localhost:16379` |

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

Live acceptance must start only the services required by each stage, execute the stage script through API Gateway, and stop application services before the next stage. MySQL and Redis may remain running between stages.

Use the constrained profile:

```bash
export DOCKER_CONFIG=/tmp/cloudclinic-docker-config
export MYSQL_PORT=13306
export REDIS_PORT=16379
export API_GATEWAY_PORT=18080
export FRONTEND_PORT=15173
export VITE_API_BASE_URL=http://localhost:18080
export JAVA_OPTS='-Xms32m -Xmx144m -XX:MaxMetaspaceSize=112m -XX:ReservedCodeCacheSize=32m -Xss256k -XX:ActiveProcessorCount=1 -XX:+ExitOnOutOfMemoryError'
```

Run the staged orchestrator:

```bash
STRICT_LIVE=1 ./scripts/system_staged_acceptance.sh
```

The latest passing constrained-profile report is:

```text
deliverables/acceptance/system_staged_acceptance_20260620130714.md
```

That report records:

```text
dockerConfig: /tmp/cloudclinic-docker-config
gatewayPublicUrl: http://localhost:18080
frontendPublicUrl: http://localhost:15173
LIVE_SYSTEM_ASSERTION_PASS
```

Application containers may show `Exited (137)` after a stage. In this workflow that means the stage stopped services to release memory; it is not a failure by itself. Confirm MySQL and Redis remain healthy with:

```bash
DOCKER_CONFIG=/tmp/cloudclinic-docker-config docker compose ps -a
```

Offline material generation:

```bash
MODE=offline ./scripts/p0_acceptance.sh
MODE=offline ./scripts/full_flow_acceptance.sh
./scripts/demo_story.sh
```

Strict live acceptance:

```bash
MODE=live STRICT_LIVE=1 ./scripts/p0_acceptance.sh
MODE=live ./scripts/full_flow_acceptance.sh
./scripts/exception_scenarios.sh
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
- Verify all Flyway versions are unique per service before a strict live startup. In the current tree, `notification-service` contains two `V1_3_0__*.sql` migrations; this should be resolved or consciously handled before relying on Flyway validation in a clean database deployment.
- Full-stack startup is resource-heavy because every backend image builds from source. For narrow review, start MySQL, Redis, gateway, and only the services under test, then use offline scripts for offline evidence.
