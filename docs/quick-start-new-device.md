# 新设备快速启动项目

本文档用于新电脑、服务器或同事本地环境从零启动本项目。项目由 Vue 3 前端、Spring Boot 3 微服务、MySQL、API Gateway、WebSocket 和 SSE 组成。

## 1. 环境要求

- Docker Desktop 或 OrbStack，需支持 `docker compose`
- Node.js 20+ 和 npm，用于本地前端开发模式
- Git
- 可用端口：`5173`、`8080`、`3306`

## 2. 首次配置

在项目根目录执行：

```bash
cp .env.example .env
```

必须修改 `.env` 中的两个密钥：

```text
JWT_SIGNING_SECRET
SERVICE_TOKEN_SECRET
```

生产或演示服务器建议使用 32 字节以上随机字符串。真实模型密钥写入：

```text
DEEPSEEK_API_KEY
```

没有真实模型密钥或余额不足时，AI 服务会以降级结果继续支撑演示，不应阻塞业务主流程。

## 3. 启动后端和生产前端容器

全量构建并启动：

```bash
docker compose up -d --build
```

查看状态：

```bash
docker compose ps
```

检查网关：

```bash
curl http://127.0.0.1:8080/actuator/health
```

默认端口：

- 前端：http://localhost:5173
- 网关：http://localhost:8080
- API 文档：http://localhost:8080/doc.html
- OpenAPI JSON：http://localhost:8080/v3/api-docs

默认只把网关和 MySQL 绑定到 `127.0.0.1`，服务器部署时建议由 Nginx 或云负载均衡暴露前端域名，不要直接公开 MySQL。

## 4. 本地前端开发模式

如果需要按课程要求“前端本地 `npm run dev`，其他微服务 Docker 启动”，可以这样启动：

```bash
docker compose up -d mysql auth-service catalog-service patient-service registration-service outpatient-service medical-tech-service treatment-service prescription-service billing-service pharmacy-service medical-record-service ai-service notification-service ops-service api-gateway
cd frontend
npm install
npm run dev -- --host 0.0.0.0 --port 5173
```

前端通过同源 `/api` 访问网关，通过 `/ws` 连接 WebSocket。Vite 已在 `frontend/vite.config.ts` 中代理：

- `/api` -> `http://localhost:8080`
- `/ws` -> `ws://localhost:8080`

生产前端镜像使用 `frontend/nginx.conf` 代理到 Docker 网络内的 `api-gateway:8080`。

## 5. 修改微服务后的重建方式

只修改某个微服务时，不需要重建全部镜像。示例：

```bash
docker compose build billing-service
docker compose up -d billing-service
```

也可以使用脚本：

```bash
scripts/rebuild-service.sh billing-service
```

可用服务名：

```text
mysql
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

## 6. 联调验证清单

启动后建议按顺序检查：

1. `docker compose ps` 中 MySQL 为 healthy，其余服务为 Up。
2. `curl http://127.0.0.1:8080/actuator/health` 返回 `UP`。
3. 浏览器打开 `http://localhost:5173/login`。
4. 浏览器打开 `http://localhost:8080/doc.html`，确认接口文档可访问。
5. 浏览器打开 `http://localhost:8080/v3/api-docs`，确认 OpenAPI JSON 可访问。
6. 登录任意角色后，前端业务接口走 `/api`，控制台无 CORS 错误。
7. 通知 WebSocket 走 `/ws/notifications`。
8. AI 流式响应走 `/api/ai/stream-sessions/{sessionNo}/events`。

## 7. 常见问题

- `JWT_SIGNING_SECRET` 或 `SERVICE_TOKEN_SECRET` 未设置：Docker Compose 会直接提示缺少环境变量，按第 2 节补 `.env`。
- `5173` 被占用：修改 `.env` 中的 `FRONTEND_PORT`，或本地开发时修改 `npm run dev -- --port <port>`。
- `8080` 被占用：修改 `.env` 中的 `GATEWAY_PORT`。
- 前端访问接口 401：确认登录 token 没过期，或重新登录。
- WebSocket 连接失败：确认网关容器正常，前端访问路径是同源 `/ws/notifications`。
- 需要清空演示数据：执行 `docker compose down -v` 后再 `docker compose up -d --build`。
