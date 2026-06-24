# 新设备 Docker 快速启动指南

本文档用于新电脑或服务器从零启动本项目。项目已整理为根目录 `docker-compose.yml` 一键编排，包含 MySQL、后端 Spring Boot 微服务、API Gateway 和前端 Nginx 镜像。

## 1. 准备环境

安装以下工具：

- Git
- Docker Desktop、OrbStack 或 Docker Engine + Docker Compose v2

确认端口未被占用：

```bash
lsof -i :3306
lsof -i :8080
lsof -i :5173
```

默认端口：

- `5173`: 前端入口
- `8080`: API Gateway
- `3306`: MySQL

如果端口被占用，可以在 `.env` 中修改 `FRONTEND_PORT`、`GATEWAY_PORT`、`MYSQL_PORT`。

默认情况下，前端端口对外监听，网关和数据库只监听本机：

```env
GATEWAY_BIND_ADDRESS=127.0.0.1
MYSQL_BIND_ADDRESS=127.0.0.1
```

如果确实需要让局域网或公网直接访问网关，可以显式改成 `0.0.0.0`。数据库不建议对公网开放。

## 2. 拉取代码

```bash
git clone <your-repository-url>
cd MedicalHealth
```

后续命令都在项目根目录执行。

## 3. 创建本地环境变量

```bash
cp .env.example .env
```

必须修改 `.env` 中的密钥和模型 API Key：

```env
JWT_SIGNING_SECRET=<至少 32 字节的 JWT 密钥>
SERVICE_TOKEN_SECRET=<至少 32 字节的服务间调用密钥>
DEEPSEEK_API_KEY=<你的 DeepSeek API Key>
```

可以用下面的命令生成随机密钥：

```bash
openssl rand -base64 48
openssl rand -base64 48
```

注意：

- `.env` 已被 `.gitignore` 忽略，不要提交真实密钥。
- `.env.example` 只放占位符，给协作者复制使用。
- 不要把 `docker compose config` 的完整输出发到公共渠道，因为它会展开本机 `.env` 中的真实值。

## 4. 一键构建并启动

```bash
docker compose up -d --build
```

第一次启动会下载 Maven、Node 和 Docker 镜像依赖，耗时会比较久。构建成功后，Docker Compose 会依次启动：

- `mysql`
- 业务微服务：`auth-service`、`catalog-service`、`patient-service` 等
- `api-gateway`
- `frontend`

查看状态：

```bash
docker compose ps
```

所有服务应为 `Up`，MySQL 应为 `healthy`。

## 5. 验证访问

网关健康检查：

```bash
curl http://localhost:8080/actuator/health
```

预期返回：

```json
{"status":"UP","groups":["liveness","readiness"]}
```

前端入口：

```text
http://localhost:5173
```

API 文档：

```text
http://localhost:8080/doc.html
```

前端生产镜像由 Nginx 提供静态资源，并把同源 `/api/`、`/ws/`、`/doc.html` 代理到 Compose 网络里的 `api-gateway:8080`。因此部署到服务器时，前端代码不需要写死服务器公网网关地址。

## 6. 日常开发和单服务重建

如果只修改了某个后端微服务，不需要重建全部镜像。直接重建对应 Compose service：

```bash
docker compose build billing-service
docker compose up -d billing-service
```

也可以使用脚本：

```bash
scripts/rebuild-service.sh billing-service
```

常用服务名：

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

如果只想看日志：

```bash
docker compose logs -f api-gateway
docker compose logs -f billing-service
docker compose logs -f frontend
```

## 7. 停止、重启和重置数据

停止服务但保留数据库数据：

```bash
docker compose down
```

重新启动已有容器：

```bash
docker compose up -d
```

彻底清空数据库并从迁移脚本重新初始化：

```bash
docker compose down -v
docker compose up -d --build
```

数据库数据保存在 Docker volume `medicalhealth_cloudclinic-mysql-data`。

## 8. 服务器部署建议

生产服务器推荐只对公网暴露前端入口，由前端 Nginx 在容器网络内转发 API：

```env
FRONTEND_PORT=80
GATEWAY_BIND_ADDRESS=127.0.0.1
GATEWAY_PORT=8080
MYSQL_BIND_ADDRESS=127.0.0.1
MYSQL_PORT=3306
```

如果服务器前面还有 Nginx、Caddy、负载均衡或 HTTPS 网关，可以保持：

```env
FRONTEND_PORT=5173
```

然后让外部反向代理把公网域名转发到：

```text
http://127.0.0.1:5173
```

生产环境通常不需要把 `GATEWAY_PORT=8080` 和 `MYSQL_PORT=3306` 暴露给公网。当前 Compose 默认把它们绑定在 `127.0.0.1`，需要更严格时，可以在服务器防火墙或外层反向代理中只开放 80/443。

## 9. 常见问题

端口被占用：

```bash
lsof -i :5173
lsof -i :8080
lsof -i :3306
```

然后修改 `.env` 中对应端口，或停止占用端口的旧服务。

环境变量缺失：

```bash
cp .env.example .env
```

再补齐 `JWT_SIGNING_SECRET`、`SERVICE_TOKEN_SECRET`、`DEEPSEEK_API_KEY`。

查看启动失败原因：

```bash
docker compose ps --all
docker compose logs --tail=200 <service-name>
```

MySQL 初始化慢：

```bash
docker compose logs -f mysql
```

等待状态变为 `healthy` 后，其它服务会继续启动。

Maven 或 npm 依赖下载慢：

- 第一次构建慢是正常现象。
- 后续单服务重建会复用 Docker 缓存。
- 如果网络不稳定，可以重新执行 `docker compose build <service-name>`。

AI 功能不可用：

- 确认 `.env` 中 `DEEPSEEK_API_KEY` 已填写。
- 临时不启用 AI 外部调用时，可以设置 `CLOUDCLINIC_AI_DEEPSEEK_ENABLED=false` 后重启相关服务。

## 10. 本次启动验证记录

在当前机器上已使用下面的流程验证：

```bash
docker compose up -d --build
docker compose ps --all
curl http://localhost:8080/actuator/health
curl -I http://localhost:5173/
```

验证结果：

- 全量镜像构建成功。
- 所有 Compose 服务保持 `Up`。
- MySQL 状态为 `healthy`。
- API Gateway 健康检查返回 `UP`。
- 前端 Nginx 首页返回 `200 OK`。
