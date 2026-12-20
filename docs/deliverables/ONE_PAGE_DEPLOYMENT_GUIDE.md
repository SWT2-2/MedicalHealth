# MedicalHealth CloudClinic 一页部署说明

> 交付物 4/5 · 适用版本：`e65708e` · 标准栈 18 个容器，追加 `sidecar`/`monitoring` 后 22 个容器，再加 `nacos` 为 23 个

## 1. 环境要求

- Docker 24+、Docker Compose v2；宿主机可用端口：`3306`、`6379`、`8080`、`5173`、`8120`、`8121`、`9090`、`3000`、`8848`（Nacos 可选）。
- 仅在本地构建/调试时需要：JDK 17、Maven 3.9+、Node.js 20+（E2E 建议 24+）、Python 3.11+。

## 2. 一键启动

```bash
cp .env.example .env
openssl rand -hex 32   # 分别生成并填入 JWT_SIGNING_SECRET、SERVICE_TOKEN_SECRET（不得留空或使用示例值）

# A. 标准业务栈（MySQL + Redis + 15 个 Java 服务 + Vue 前端）
docker compose up -d --build

# B. 完整全栈演示（加 Python 侧车、中医药药典 RAG、MCP、Prometheus、Grafana）
LANGCHAIN_SIDECAR_ENABLED=true RAG_SIDECAR_ENABLED=true MCP_SERVER_ENABLED=true \
  docker compose --profile monitoring --profile sidecar up -d --build

# C. 追加可选 Nacos 2.3.2（默认业务栈不受影响）
docker compose --profile nacos up -d --build

# D. 全部一起启动
LANGCHAIN_SIDECAR_ENABLED=true RAG_SIDECAR_ENABLED=true MCP_SERVER_ENABLED=true \
  docker compose --profile monitoring --profile sidecar --profile nacos up -d --build

docker compose --profile monitoring --profile sidecar --profile nacos ps
```

## 3. 访问入口

| 入口 | 地址 | 说明 |
| :--- | :--- | :--- |
| Web 前端 | http://localhost:5173 | 主业务入口；3D 导航 `/nav-demo`，管理员数字孪生 `/nav-demo?tab=admin` |
| API 网关 | http://localhost:8080 | 所有 `/api/**` 统一入口 |
| API 文档 | http://localhost:8080/doc.html | 需在 `.env` 设置 `OPENAPI_ENABLED=true` |
| LangGraph 侧车 | http://localhost:8120/health | `LANGCHAIN_SIDECAR_ENABLED=true` + `sidecar` Profile |
| 中医药药典 RAG | http://localhost:8121/health | 613 味饮片 / 7,408 章节；`RAG_SIDECAR_ENABLED=true` + `sidecar` Profile |
| Prometheus / Grafana | http://localhost:9090 / http://localhost:3000 | `monitoring` Profile；Grafana 默认管理员 `admin`，密码由 `GRAFANA_ADMIN_PASSWORD` 配置（见 `.env`/`docker-compose.yml`） |
| Nacos 控制台 | http://localhost:8848/nacos/ | 可选 `nacos` Profile；本仓库未配置持久化卷与鉴权，详见 `NACOS_DEPLOYMENT.md` |

## 4. 演示账号（统一密码 `password`）

| 角色 | 账号 | 主要入口 |
| :--- | :--- | :--- |
| 患者 | `patient_demo` | 患者门户、AI 导诊/预问诊、自助挂号、费用与病历 |
| 挂号收费员 | `cashier_demo` | 窗口挂号/退号、收费、退费审批、发票日结 |
| 门诊医生 | `doctor_resp_demo` / `doctor_demo` | 患者队列、病历首页、检查检验处置申请、AI 处方/病历 |
| 检查医生 | `exam_doctor_demo` | 检查申请、患者录入、检查结果与 AI 影像分析 |
| 检验医生 | `lab_doctor_demo` | 检验采样/执行、AI 初步报告、结果回流 |
| 处置医生 | `treatment_demo` | 处置执行、记录纠错、人工复核 |
| 药房管理员 | `pharmacy_demo` | 备药发药、退药、药库管理、交易记录 |
| 系统管理员 | `admin_demo` | 基础资料、排班、RBAC、知识库/Prompt、运维事件、AI 驾驶舱、3D 数字孪生 |

> 演示环境默认启用种子账号；生产/公网部署请设置 `SPRING_PROFILES_ACTIVE=prod` 自动锁定演示账号。

## 5. 常见排查

| 现象 | 排查与处理 |
| :--- | :--- |
| 服务启动即失败，日志提示签名密钥错误 | `.env` 中 `JWT_SIGNING_SECRET`/`SERVICE_TOKEN_SECRET` 为空、短于 32 字节或仍为示例值；用 `openssl rand -hex 32` 重新生成两个不同密钥 |
| 前端能打开但接口 502/500 | `docker compose ps` 看容器健康状态；`docker compose logs -f api-gateway`；确认 `.env` 的 `GATEWAY_PORT`/`FRONTEND_PORT` 未被占用 |
| AI 返回降级结果 | 检查 `CLOUDCLINIC_AI_DEEPSEEK_ENABLED=true`、`DEEPSEEK_API_KEY`、`DEEPSEEK_MODEL`；未配置 Key 时走 `DEGRADED` 属预期降级；侧车需 `--profile sidecar` 与对应 `*_ENABLED=true` |
| 登录提示验证码错误 | 重新获取验证码；验证码 300 秒有效且一次性消费 |
| 登录提示“登录失败次数过多” | Redis 防爆破默认连续 10 次错误锁 5 分钟；数据库连续 5 次失败会锁定账号，需管理员修正账号状态 |
| Nacos 是否需要启动 | 默认不需要；只有显式使用 `--profile nacos` 才启动，当前业务服务仍通过环境变量配置服务地址 |
| 需要清空演示数据 | `docker compose --profile monitoring --profile sidecar --profile nacos down -v` 后重新启动（仅演示/开发环境） |

详细部署与 Nacos 配置见 [NACOS_DEPLOYMENT.md](NACOS_DEPLOYMENT.md)；完整功能说明见 [README.md](../../README.md) 与 [使用说明.md](../../使用说明.md)。
