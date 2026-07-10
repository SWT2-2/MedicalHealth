# MedicalHealth CloudClinic

MedicalHealth CloudClinic 是一个面向门诊诊疗场景的智慧医疗平台，覆盖患者端、医生端、运营端和移动端演示。项目采用 Spring Boot 3 微服务后端、Vue 3 前端、HarmonyOS ArkTS 模块、MySQL/人大金仓数据库脚本和 Docker Compose 部署配置。

开源仓库完整地址：https://github.com/SWT2-2/MedicalHealth

## 功能概览

- 统一认证、角色权限与服务间调用鉴权。
- 患者建档、挂号、候诊队列、门诊接诊、病历归档。
- 医嘱、处方、医技、治疗、药房、收费结算等诊疗闭环。
- AI 预问诊、病历生成、处方审核、知识库与流式响应。
- 运营管理、通知服务、API 网关和 Knife4j/OpenAPI 文档。
- Vue 3 Web 门户与 HarmonyOS 患者端演示模块。

## 仓库结构

```text
.
├── backend-services/       # Spring Boot 3 多模块微服务
├── frontend/               # Vue 3 + Vite 前端
├── harmony/                # HarmonyOS ArkTS 移动端模块
├── database/               # 数据库脚本与人大金仓示例
├── docs/                   # 项目文档、开发指南、交付说明
├── scripts/                # 辅助脚本
├── docker-compose.yml      # 根目录一键编排
├── .env.example            # 环境变量模板
└── README.md
```

## 快速启动

完整的新设备启动、服务器部署和排障说明见 [docs/quick-start-new-device.md](docs/quick-start-new-device.md)。

```bash
cp .env.example .env
docker compose up -d --build
```

启动后访问：

- 前端：http://localhost:5173
- 网关：http://localhost:8080
- API 文档：http://localhost:8080/doc.html

默认情况下，前端端口对外监听，网关和 MySQL 只绑定到 `127.0.0.1`，避免服务器部署时误暴露后端和数据库。

## 本地开发

后端构建：

```bash
cd backend-services
./mvnw clean test
```

前端开发：

```bash
cd frontend
npm install
npm run dev -- --host 0.0.0.0 --port 5173
```

更多开发流程、分支提交规范和成员分工见 [docs/development-guide.md](docs/development-guide.md)。

## 交付说明

最终提交所需材料见 [docs/delivery.md](docs/delivery.md)。源码压缩包可通过以下命令生成：

```powershell
powershell -ExecutionPolicy Bypass -File scripts/package-source.ps1
```

生成的压缩包位于 `deliverables/MedicalHealth-source-YYYYMMDD.zip`，会排除 `.git`、依赖目录、构建输出、本地密钥和打包产物自身。

## 数据和密钥

- `.env`、`backend-services/.env`、`*.env.local` 均不会提交。
- 示例配置使用 `.env.example`。
- 数据库数据保存在 Docker volume `cloudclinic-mysql-data`。
- 需要从空库重建时：

```bash
docker compose down -v
docker compose up -d --build
```
