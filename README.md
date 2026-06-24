# MedicalHealth CloudClinic

东软智慧云脑诊疗平台，包含 Spring Boot 3 微服务后端、Vue 3 前端、MySQL 和 Docker Compose 部署配置。

## 快速启动

完整的新设备启动、服务器部署和排障说明见：[docs/quick-start-new-device.md](docs/quick-start-new-device.md)。

1. 准备环境：

```bash
cp .env.example .env
```

2. 修改 `.env` 中的密钥和模型 API Key。`.env` 已被 `.gitignore` 忽略，不要提交真实密钥。

3. 构建并启动全量环境：

```bash
docker compose up -d --build
```

4. 访问：

- 前端：http://localhost:5173
- 网关：http://localhost:8080
- API 文档：http://localhost:8080/doc.html

默认情况下，前端端口对外监听，网关和 MySQL 只绑定到 `127.0.0.1`，避免服务器部署时误暴露后端和数据库。

## 只重建一个微服务

修改某个后端微服务后，只需要重建对应 compose service：

```bash
docker compose build billing-service
docker compose up -d billing-service
```

也可以使用脚本：

```bash
scripts/rebuild-service.sh billing-service
```

服务名示例：

```text
auth-service
catalog-service
patient-service
registration-service
outpatient-service
medical-tech-service
treatment-service
prescription-service
billing-service
pharmacy-service
medical-record-service
ai-service
notification-service
ops-service
api-gateway
frontend
```

前端修改后：

```bash
docker compose build frontend
docker compose up -d frontend
```

## 本地开发

后端也可以只启动基础设施和所需服务：

```bash
docker compose up -d mysql auth-service api-gateway
```

前端本地开发：

```bash
cd frontend
npm install
npm run dev -- --host 0.0.0.0 --port 5173
```

前端默认请求同源 `/api` 和 `/ws`。本地 `npm run dev` 由 Vite 代理到 `http://localhost:8080`，Docker 生产镜像由 Nginx 代理到 `api-gateway:8080`，部署到服务器域名时不需要在前端代码里写死网关地址。

## 测试

后端网关端到端测试：

```bash
cd backend-services
node scripts/e2e-gateway-test.mjs
```

前端构建测试：

```bash
cd frontend
npm run build
```

## 数据和密钥

- `.env`、`backend-services/.env`、`*.env.local` 均不会提交。
- 示例配置使用 `.env.example`。
- 数据库数据保存在 Docker volume `cloudclinic-mysql-data`。
- 需要从空库重建时：

```bash
docker compose down -v
docker compose up -d --build
```
