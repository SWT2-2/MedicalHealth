# 快速启动与部署指南

本文档用于在新设备上从零启动 MedicalHealth CloudClinic。开源仓库完整地址为：https://github.com/SWT2-2/MedicalHealth

## 1. 环境准备

建议使用以下版本或更高兼容版本：

- JDK 17
- Maven 3.9+
- Node.js 20+
- Docker 24+ 与 Docker Compose v2
- Git
- 可选：DevEco Studio，用于运行 `harmony/CloudClinicHarmonyModule`

## 2. 获取源码

```bash
git clone https://github.com/SWT2-2/MedicalHealth.git
cd MedicalHealth
```

如使用课程平台提交的源码压缩包，请解压后进入项目根目录，目录结构应与开源仓库一致。

## 3. 配置环境变量

```bash
cp .env.example .env
```

按需修改 `.env` 中的数据库密码、JWT 密钥、服务间调用密钥和 AI 模型 API Key。不要提交真实密钥，`.env` 已在 `.gitignore` 中排除。

## 4. Docker Compose 一键启动

在项目根目录执行：

```bash
docker compose up -d --build
```

启动完成后访问：

- 前端：http://localhost:5173
- API 网关：http://localhost:8080
- API 文档：http://localhost:8080/doc.html

查看服务状态：

```bash
docker compose ps
docker compose logs -f api-gateway
```

停止服务：

```bash
docker compose down
```

清空数据库并重新初始化：

```bash
docker compose down -v
docker compose up -d --build
```

## 5. 后端本地构建

```bash
cd backend-services
./mvnw clean test
```

Windows PowerShell：

```powershell
cd backend-services
.\mvnw.cmd clean test
```

如需只启动基础设施与部分服务，可在根目录执行：

```bash
docker compose up -d mysql auth-service api-gateway
```

## 6. 前端本地开发

```bash
cd frontend
npm install
npm run dev -- --host 0.0.0.0 --port 5173
```

前端默认请求同源 `/api` 和 `/ws`。Vite 开发环境由 `frontend/vite.config.ts` 代理到 `http://localhost:8080`，Docker 生产镜像由 Nginx 代理到 `api-gateway:8080`。

构建前端：

```bash
cd frontend
npm run build
```

## 7. HarmonyOS 模块

HarmonyOS 端位于 `harmony/CloudClinicHarmonyModule`，建议使用 DevEco Studio 打开并运行。若需要命令行构建，请先确认本机 HarmonyOS SDK、Hvigor 和签名配置已完成。

注意：`build/`、`.hvigor/`、`node_modules/`、`local.properties` 属于本地生成或本机配置内容，不应提交到仓库。

## 8. 常见问题

### 端口占用

如果 `5173` 或 `8080` 被占用，请在 `.env` 中修改 `FRONTEND_PORT` 或后端服务端口映射后重启。

### 前端无法访问接口

确认 `api-gateway` 已正常启动，并查看网关日志：

```bash
docker compose logs -f api-gateway
```

### 数据库初始化失败

确认 Docker volume 中没有旧数据。必要时执行：

```bash
docker compose down -v
docker compose up -d --build
```
