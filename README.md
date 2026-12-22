# MedicalHealth CloudClinic 智慧门诊医疗平台

开源仓库地址：https://github.com/SWT2-2/MedicalHealth

MedicalHealth CloudClinic 是一个面向门诊诊疗全流程的微服务智慧医疗平台，覆盖**患者预问诊与自助挂号、窗口挂号收费、门诊医生接诊、检查检验、处置治疗、处方审核、药房发药退药、病历生成归档、AI 运营驾驶舱与微服务可观测性治理**全链路，面向课程评审、系统演示与工程交接。

<a id="business-flow"></a>
## 业务全景流程图（8 泳道）

![MedicalHealth 8 泳道完整业务流程图](docs/assets/medicalhealth_business_flowchart.png)

> 矢量版（PPT/打印可无损缩放）：[docs/assets/medicalhealth_business_flowchart.svg](docs/assets/medicalhealth_business_flowchart.svg)。流程图按 **患者、挂号收费员、门诊医生、检查医生、检验医生、处置医生、药房管理员、管理员** 8 个泳道展开，覆盖注册/预问诊、挂号收费、接诊开单、检查检验与处置执行、处方药房、病历归档、AI 运营治理与院内 3D 导航的完整业务闭环。

<a id="toc"></a>
## 目录

- [业务全景流程图（8 泳道）](#business-flow)
- [交付文档索引](#deliverables)
- [1. 项目简介](#sec-1)
- [2. 全景技术栈一览](#sec-2)
- [3. 系统架构与目录结构](#sec-3)
- [4. 核心功能模块](#sec-4)
- [5. 安装部署指南](#sec-5)
- [6. 演示账号与核心体验路径](#sec-6)
- [7. 自动化测试与全链路验证](#sec-7)
- [8. 注意事项](#sec-8)

<a id="deliverables"></a>
## 交付文档索引

| 文档 | 内容 |
| :--- | :--- |
| [SECURITY_GOVERNANCE_REPORT.md](docs/deliverables/SECURITY_GOVERNANCE_REPORT.md) | 信息安全风险清单、RBAC 越权防护、Spring Security + JWT + Captcha + Redis 防爆破、数据脱敏、病历 MD5 完整性、AES-GCM 工具、异常检测与安全测试结论 |
| [PERFORMANCE_OPTIMIZATION_REPORT.md](docs/deliverables/PERFORMANCE_OPTIMIZATION_REPORT.md) | 基于 `scripts/perf/` 的压测方法、MySQL 索引与连接池治理、Redis 缓存优化、Resilience4j 熔断限流、Prometheus/Grafana 监控与优化前后说明 |
| [AI_PROMPT_INTERACTION_LOG.md](docs/deliverables/AI_PROMPT_INTERACTION_LOG.md) | 按天分节的 AI 辅助提示词交互记录（架构升级、安全治理、T4-1/T4-2/T4-3 与中医药 RAG、前端大屏与 3D 导航） |
| [ONE_PAGE_DEPLOYMENT_GUIDE.md](docs/deliverables/ONE_PAGE_DEPLOYMENT_GUIDE.md) | 一页部署说明：环境要求、一键启动（含 `sidecar`/`monitoring`/`nacos`）、演示账号与排查 |
| [NACOS_DEPLOYMENT.md](docs/deliverables/NACOS_DEPLOYMENT.md) | 可选 Nacos 2.3.2 服务注册与配置中心说明、接入边界与配置示例 |
| [MANUAL_ACCEPTANCE_GUIDE.md](docs/MANUAL_ACCEPTANCE_GUIDE.md) | 逐页逐按钮全流程人工验收操作手册（9 角色、3 大 AI 助手、3D 导航与孪生、ECharts 驾驶舱、ROOT 43 菜单） |
| [使用说明.md](使用说明.md) | 面向演示与验收的角色操作手册 |
| [开发指南.md](开发指南.md) | 开发环境、分层规范、测试与提交前检查 |

相关文档：

- 院内 3D 智能导航与数字孪生设计说明：[docs/HOSPITAL_3D_NAVIGATION_DESIGN.md](docs/HOSPITAL_3D_NAVIGATION_DESIGN.md)
- T4-1/T4-2/T4-3 API 契约：[docs/api/T4-1-ai-triage-api.md](docs/api/T4-1-ai-triage-api.md)、[docs/api/T4-2-prescription-assistant-api.md](docs/api/T4-2-prescription-assistant-api.md)、[docs/api/T4-3-medical-record-assistant-api.md](docs/api/T4-3-medical-record-assistant-api.md)

---

<a id="sec-1"></a>
## 1. 项目简介

系统围绕医院门诊真实业务闭环设计，采用**前后端分离 + Java 微服务 + Python AI 侧车异构架构**：

- **业务闭环完整**：完整打通「患者预问诊 → 挂号/缴费 → 候诊叫号 → 医生接诊/初诊/诊断 → 开立检验/检查/治疗/处方 → 统一收费/退费/日结 → 医技报告回流 & 治疗执行 → 药房配发/退药回滚库存 → 病历归档 → 患者门户与实时通知」正向与逆向全链路。
- **异构 AI 智能体架构**：集成 **Spring AI 1.1.8（原生 Tool Calling + 两阶段人工确认）**、**Python FastAPI + LangChain / LangGraph 4 节点分诊状态图侧车**、**中医药药典 RAG 侧车（《中国药典》2025 年版一部，`ai-rag-sidecar:8121`）**、**Spring AI MCP Server（Streamable HTTP `/mcp`）**、**知识库 RAG（分块/向量化/索引治理）**、**Prompt 版本治理** 与 **SSE 流式响应**。
- **微服务高可用与可观测性**：集成 **Redis 7** 分布式缓存、**Resilience4j** 熔断与限流、**Outbox / Inbox** 最终一致性事件补偿、**Micrometer + Prometheus + Grafana** 指标监控大盘，以及基于 **Apache ECharts** 的管理员 **AI 运营驾驶舱**。
- **多端与国产化扩展**：包含 **HarmonyOS ArkTS** 患者挂号模块与万能卡片，以及 **KingbaseES V8** 国产数据库适配示例。

---

<a id="sec-2"></a>
## 2. 全景技术栈一览

| 层次 | 核心技术与版本 | 在本项目中的实际落地 |
| :--- | :--- | :--- |
| **后端微服务框架** | Java 17、Spring Boot `3.5.15`、Spring Cloud `2025.0.3`（Gateway WebFlux）、Spring Security + JWT、Spring Data JPA / Hibernate `6.6`、Flyway、OpenAPI Knife4j | 18 个 Maven 模块（14 个业务 WebMVC 微服务 + 1 个响应式 API 网关 + 2 个公共基础库 + 聚合根 POM）；统一 JWT 鉴权、BCrypt 口令存储、服务间 `ServiceToken`、细粒度 RBAC 与网关鉴权/身份头剥离 |
| **服务注册与配置中心（可选）** | Nacos `2.3.2`（`nacos` Profile，standalone） | `docker compose --profile nacos up -d` 可启动可选 Nacos；当前业务服务仍使用静态环境变量地址，接入边界与配置示例见 [NACOS_DEPLOYMENT.md](docs/deliverables/NACOS_DEPLOYMENT.md) |
| **数据存储与迁移** | MySQL `8.0`、Flyway、HikariCP、KingbaseES V8（适配示例） | 按业务域拆分独立 Schema（`his_auth`、`his_catalog`、`his_registration`、`his_ai` 等）；Flyway 自动管理表结构与种子数据，JPA `ddl-auto: validate`、`open-in-view: false`，复合索引覆盖排班/账单/病历/AI 记录等查询 |
| **分布式缓存** | Redis `7`（`redis:7.4-alpine`，Spring Data Redis + Lettuce） | 登录验证码、账号快照与角色权限缓存、网关 `tokenVersion`/`permissionsVersion` 热校验、科室/药品/诊疗项目 Cache-Aside 与写后失效、登录失败计数；TTL 抖动、空值占位，Redis 故障时降级回源 MySQL |
| **AI 编排与大模型** | Spring AI `1.1.8`、DeepSeek API（OpenAI 兼容协议，支持 `deepseek-chat` / `deepseek-flash` 及 `DEEPSEEK_THINKING_ENABLED` 开关） | 三大临床 Agent（分诊挂号 T4-1、处方审核 T4-2、病历归档 T4-3）、原生 Tool Calling 与脱敏审计、两阶段 `PendingAction` 人工确认、知识库 RAG、Prompt 版本管理、SSE 流式对话 |
| **异构 AI 侧车** | Python `3.11`、FastAPI、Uvicorn、LangChain、LangGraph、Pydantic v2 | `ai-langchain-sidecar/` 独立容器，内置**导诊**（`collect_intent → symptom_analyze → dept_route → safety_check`）与**处方安全审核**（`collect_context → ddi_allergy_screen → dosage_llm_review → risk_gate`）双 4 节点 `StateGraph`，含分句级临床过敏否定词解析、红旗/高危拦截与确定性降级兜底 |
| **中医药药典 RAG 侧车** | Python `3.11`、FastAPI、Uvicorn、BM25（可选本地 BGE 向量 + RRF 融合） | `ai-rag-sidecar/` 独立容器（宿主机 `:8121`，`profiles: ["sidecar"]`），内置《中国药典》2025 年版一部 **613 味饮片 / 7,408 章节**结构化语料，默认 `BM25_ONLY`、可选 `HYBRID_RRF`；只读返回可引证药典原文，`ai-service` 经 Resilience4j `ragSidecar` 熔断/限流调用，纯西药处方零调用 |
| **AI 协议标准化** | Spring AI MCP Server `1.1.8`（`protocol: STREAMABLE`，端点 `/mcp`） | 面向内部可信客户端暴露 4 个严格只读临床工具（`listDepartments`、`searchMedicines`、`checkDrugInteractions`、`resolveClinicalRule`），并由角色 RBAC 保护 |
| **安全治理** | Spring Security + JWT + BCrypt、Captcha、Redis 防爆破锁定、数据脱敏、MD5 完整性、AES-256-GCM、医疗业务异常检测 | `LoginLockService`（默认 10 次失败/5 分钟，数据库连续 5 次失败锁定账号）；`SensitiveDataMasker` + `GET /api/patient/profile/masked` + 前端脱敏切换；`ContentDigestUtil` + `GET /api/medical-records/{id}/integrity`；`AesGcmPayloadCipher`；`GET /api/auth/security/policy`；`GET /api/ai/ops/anomaly-detection`；启动期 `SecuritySecretPolicy` 强校验 |
| **高可用与容错治理** | Resilience4j `2.2.0`（`@CircuitBreaker` + `@RateLimiter`）、Spring AOP、Outbox/Inbox 模式、幂等拦截（`Idempotency-Key`） | 保护 DeepSeek 大模型与 LangGraph 侧车调用，自动熔断/限流并优雅降级；跨服务写操作通过 Outbox/Inbox + 死信重放保障最终一致性 |
| **可观测性与监控** | Spring Boot Actuator、Micrometer、Prometheus `v2.55.1`、Grafana `11.3.1` | 7 个核心微服务内部暴露 `/actuator/prometheus`，自动挂载 `CloudClinic AI Observability Overview` 大盘，监控 HTTP QPS/P95/P99、JVM、HikariCP、Resilience4j 与 `cloudclinic_ai_calls_total`；`monitoring` Profile 一键启动 |
| **Web 前端与可视化** | Vue `3.5`、TypeScript `6`、Vite `8`、Pinia `3`、Vue Router `4`、Element Plus `2.14`、Apache ECharts `5.6`、Three.js `0.187`（WebGL2 渲染）、Axios、Nginx | 角色化动态菜单与 16 个业务工作台（含 ROOT 43 菜单快捷搜索、移动端响应式抽屉）、WebSocket 实时通知、AI 导诊安全 Markdown 渲染与 SSE 流式响应；管理员 **AI 运营驾驶舱**（3×2 KPI + 2×2 无重叠 ECharts + 异常检测卡片）、**东软云医院院内 3D 智能导航与数字孪生**；支持患者摘要脱敏切换、MD5 完整性徽标、医技 AI 分诊排序、检验指标趋势折线图与 PDF 导出 |
| **移动端与鸿蒙** | HarmonyOS ArkTS（Stage 模型 + 万能卡片） | `frontend/harmony/CloudClinicHarmonyModule` 患者登录、AI 预问诊、挂号、候诊时间线与桌面卡片 |
| **容器化与工程质量** | Docker、Docker Compose v2（`sidecar` / `monitoring` / `nacos` Profile）、Maven Enforcer、JUnit 5 / Mockito、`pytest`、Vitest、Node 24 E2E、k6 / WebRunner | 22+ 容器编排；Maven Enforcer 依赖收敛；`scripts/e2e-business-verify.mjs` 29 项 0-Mock 业务回归；`scripts/perf/swt3-load-test.js` 与 `scripts/perf/webrunner-scenarios.md` 压测口径 |

---

<a id="sec-3"></a>
## 3. 系统架构与目录结构

### 3.1 仓库目录结构

```text
MedicalHealth
├── backend-services/                 Spring Boot 3.5 微服务后端（18 个 Maven 模块）
│   ├── common-lib-core/              统一响应、全局异常、JWT/ServiceToken、Redis 缓存契约、OpenAPI
│   ├── common-lib/                   JPA 审计、幂等控制、Outbox/Inbox 事件引擎、Micrometer Prometheus
│   ├── api-gateway/                  Spring Cloud Gateway 统一网关、路由、鉴权、WebSocket、Knife4j 聚合
│   ├── database/kingbase/            KingbaseES V8 国产数据库 SQL 与示例服务
│   └── *-service/                    14 个独立业务微服务
├── ai-langchain-sidecar/             Python FastAPI + LangChain/LangGraph 4 节点分诊侧车
├── ai-rag-sidecar/                   Python FastAPI 中医药药典 RAG 侧车（613 味饮片 / 7,408 章节，BM25 / HYBRID_RRF）
├── frontend/                         Vue 3 + TypeScript + Element Plus + ECharts 前端
│   └── harmony/                      HarmonyOS ArkTS 患者挂号与万能卡片模块
├── monitoring/                       Prometheus 抓取配置 + Grafana 自动 Provision 与监控大盘 JSON
├── scripts/                          全链路 E2E 校验、AI Agent 冒烟、性能压测与交付物打包脚本
│   ├── e2e-business-verify.mjs       全链路 5 大闭环 29 项 0-Mock 业务自动化验证脚本
│   ├── smoke-swt3-agents.sh          T4-1/T4-2/T4-3 AI Agent 两阶段闭环冒烟脚本（三分支，可按需跳过）
│   └── perf/                         k6 压测脚本（swt3-load-test.js）与 WebRunner 导入清单
├── docs/                             架构、设计、技术栈升级与测试规范文档
│   ├── assets/                       8 泳道业务流程图 PNG + SVG 矢量版
│   ├── deliverables/                 5 份实训交付文档（安全、性能、AI 交互日志、一页部署、Nacos）
│   ├── api/                          T4-1/T4-2/T4-3 API 契约
│   └── tasks/                        任务书
├── docker-compose.yml                根目录一键部署入口（支持 monitoring / sidecar / nacos Profile）
└── .env.example                      环境变量配置模板
```

### 3.2 服务与基础设施端口一览

完整演示栈（`--profile monitoring --profile sidecar`）共 **22 个容器**：标准业务栈 18 个（MySQL + Redis + 15 个 Java 微服务 + Vue 前端），追加 `sidecar` Profile 的 2 个 Python 侧车（`ai-langchain-sidecar:8120`、`ai-rag-sidecar:8121`）与 `monitoring` Profile 的 2 个监控组件（`prometheus:9090`、`grafana:3000`）。再附加 `--profile nacos` 为 **23 个容器**（可选 Nacos 2.3.2，默认不启动）。

| 组件 / 服务 | 容器内端口 | 宿主机默认端口 | 职责说明 |
| :--- | :---: | :---: | :--- |
| `frontend` (Nginx) | 8080 | `5173` | Web 前端静态托管与 `/api`、`/ws` 反向代理 |
| `api-gateway` | 8080 | `8080` | 统一 API 网关、鉴权校验、SSE/WS 路由、OpenAPI 文档聚合 (`/doc.html`) |
| `auth-service` | 8101 | 仅内网 | 登录、验证码、JWT/刷新令牌、角色绑定、细粒度 RBAC 权限、Redis 热校验 |
| `catalog-service` | 8102 | 仅内网 | 科室、医生、排班、药品/医疗项目字典、处方模板、AI 排班建议、Redis 缓存 |
| `patient-service` | 8103 | 仅内网 | 患者注册与档案、预问诊会话、AI 分诊结果与推荐医生 |
| `registration-service` | 8104 | 仅内网 | 患者/窗口挂号、退号、候诊队列叫号/跳过/重呼/接诊/完诊 |
| `outpatient-service` | 8105 | 仅内网 | 门诊就诊病例、初诊、诊断、AI 建议草稿、检查/检验/处置医嘱确认 |
| `medical-tech-service` | 8106 | 仅内网 | 检查 (`EXAMINATION`) / 检验 (`LAB_TEST`) 任务、AI 初步报告与影像分析、结果回流 |
| `treatment-service` | 8107 | 仅内网 | 处置治疗任务接收/执行/记录/纠错/人工复核/完成 |
| `prescription-service` | 8108 | 仅内网 | 处方草案、AI 合理用药审核、高风险覆盖确认、撤回与退费终态同步 |
| `billing-service` | 8109 | 仅内网 | 收费单、支付、退费申请与审批/拒绝/人工关闭、电子发票、门诊日结 |
| `pharmacy-service` | 8110 | 仅内网 | 发药订单、备药/发药、退药与事件驱动库存回滚、药库库存维护与流水 |
| `medical-record-service` | 8111 | 仅内网 | 病历草稿、AI 病历生成、正式病历保存、归档前检查、病案归档 |
| `ai-service` | 8112 | 仅内网 | Spring AI Agent 编排、Tool Calling、RAG 知识库、Prompt 治理、MCP Server (`/mcp`)、Resilience4j、AI 运营大盘接口 |
| `notification-service` | 8113 | 仅内网 | 业务事件消费、站内通知持久化、WebSocket 实时推送与已读回执 |
| `ops-service` | 8114 | 仅内网 | 全链路 13 服务 Outbox / Inbox / Dead-Letter 聚合监控、事件重放与跳过 |
| `ai-langchain-sidecar` | 8120 | `8120` (`sidecar` Profile) | Python FastAPI + LangGraph 4 节点分诊状态图侧车 |
| `ai-rag-sidecar` | 8121 | `8121` (`sidecar` Profile) | 中医药药典只读 RAG 侧车（613 味饮片 / 7,408 章节，BM25 / HYBRID_RRF，Resilience4j `ragSidecar` 熔断限流） |
| `mysql` | 3306 | `3306` | MySQL 8.0 数据库（各服务独立 Schema） |
| `redis` | 6379 | `6379` | Redis 7 分布式缓存与验证码/版本校验存储 |
| `prometheus` | 9090 | `9090` (`monitoring` Profile) | 抓取 7 个核心微服务 `/actuator/prometheus` 指标 |
| `grafana` | 3000 | `3000` (`monitoring` Profile) | 预配置数据源与 `CloudClinic AI Observability Overview` 监控大盘 |
| `nacos` | 8848（gRPC 9848/9849 容器内） | `8848` (`nacos` Profile) | 可选 Nacos 2.3.2 standalone 注册/配置中心；当前仅提供容器，业务默认静态地址，详见 [NACOS_DEPLOYMENT.md](docs/deliverables/NACOS_DEPLOYMENT.md) |

### 3.3 8 大业务流程（8 泳道全景）

与顶部流程图一致，系统按 8 个角色泳道组织 8 大业务流程；右侧列出关键服务与 AI 能力：

| # | 泳道 / 业务流程 | 主链路 | 关键服务与能力 |
| :---: | :--- | :--- | :--- |
| 1 | 患者 · 自助就医与智能导诊 | 注册/登录 → AI 智能导诊/预问诊 → 自助挂号缴费 → 院内 3D 导航 → 报告/处方/病历查看 | `patient-service`、`registration-service`、T4-1 导诊 Agent、LangGraph 4 节点分诊 |
| 2 | 挂号收费员 · 窗口挂号收费与退费 | 窗口建档/挂号 → 收费 → 退号/退费审批 → 发票与门诊日结 | `registration-service`、`billing-service`、收费单/退费/发票/日结 |
| 3 | 门诊医生 · 接诊诊断与医嘱 | 叫号接诊 → 初诊/诊断 → AI 诊断建议 → 检查/检验/处置医嘱确认 | `outpatient-service`、T4-2 处方 Agent（TCM RAG + 十八反）、T4-3 病历 Agent |
| 4 | 检查医生 · 检查执行与报告回流 | 检查队列/到检 → 执行 → AI 初步报告/影像分析 → 人工复核回流 | `medical-tech-service`（`EXAMINATION`）、AI 影像辅助分析 |
| 5 | 检验医生 · 采样检验与趋势回看 | 检验队列/采样录入 → 执行 → AI 初步报告 → 人工复核回流 → 医生端趋势图 | `medical-tech-service`（`LAB_TEST`）、ECharts 检验趋势与 PDF 导出 |
| 6 | 处置医生 · 处置治疗与复核 | 处置队列/患者录入 → 执行处置 → 记录/纠错 → 人工复核完成 | `treatment-service`、处置任务状态机与复核 |
| 7 | 药房管理员 · 发药退药与库存 | 备药发药 → 退药申请 → 收费退费终态联动退药并回滚库存 → 药库/流水 | `pharmacy-service`、`prescription-service`、Outbox 库存回滚 |
| 8 | 管理员 · 运营治理与空间孪生 | 基础资料/排班/RBAC → 知识库/RAG/Prompt → AI 运营驾驶舱与异常检测 → 运维事件 → 3D 数字孪生大屏 | `catalog-service`、`auth-service`、`ai-service`、`ops-service`、ECharts + Three.js |

---

<a id="sec-4"></a>
## 4. 核心功能模块

### 4.1 认证、角色与权限治理
- 图形验证码挑战（4 位、300 秒、一次性消费）、员工/患者登录、Token 刷新与登出；JWT 无状态鉴权与 Redis 账号版本快路径校验；
- 内置 8 类业务角色：`ADMIN`、`CASHIER`、`DOCTOR`、`EXAM_DOCTOR`、`LAB_DOCTOR`、`TREATMENT`、`PHARMACY`、`PATIENT`；
- 细粒度菜单与按钮级权限（`permissionsVersion` 驱动前端实时同步），接入 Redis 7 加速版本校验。
- **Redis 登录防爆破**：`LoginLockService` 按用户名计数，默认连续 10 次密码错误锁定 5 分钟（`auth:login:fail:{username}`，可经 `LOGIN_LOCK_*` 环境变量调整）；数据库连续 5 次失败还会锁定账号（`LoginAttemptService`）；Redis 不可用时 fail-open 并由数据库策略兜底。
- **安全策略接口**：`GET /api/auth/security/policy` 返回脱敏/完整性/加密算法与登录锁定实时配置，不包含任何密钥。

### 4.2 患者门户与智能导诊
- 患者注册、档案与过敏史/既往史维护、自助挂号/退号、费用支付、检查检验报告/处方/发药状态/归档病历回看；
- **患者隐私脱敏**：患者摘要默认脱敏展示手机号与证件号，可一键切换明文/脱敏；后端提供 `GET /api/patient/profile/masked`（别名 `/api/patients/me/masked`），仅返回脱敏后的姓名、手机号、证件号；
- **T4-1 智能分诊 Agent**：患者描述症状后，联动 Spring AI Tool Calling 与 Python LangGraph 4 节点状态图（`collect_intent → symptom_analyze → dept_route → safety_check`），识别红旗急诊症状、推荐科室与实时可用排班，并通过两阶段 `PendingAction` 确认生成真实挂号单。

### 4.3 窗口挂号、收费与财务闭环
- 窗口建档与代挂号、退号号源自动释放与退款联动；
- 挂号费/检查检验费/处置费/处方费统一收费、退费申请与复核审批/拒绝/人工关闭、发票开具与补打、门诊日结。

### 4.4 门诊医生工作站与 AI 临床助手
- 候诊队列管理（叫号、过号跳过、重呼、接诊、完诊）与门诊病历首页聚合视图；
- 初诊记录、诊断录入、检验/检查/治疗医嘱确认与结果回看；
- **T4-2 智能处方 Agent（全技术栈旗舰模块）**：融合 **Spring AI 1.1.8 Tool Calling + Python FastAPI/LangGraph 4 节点处方安全状态图 + 确定性 DDI/过敏临床规则引擎 + 独立 Resilience4j `langchainSidecarPrescription` 熔断限流 + Spring AI MCP 3 大处方工具 + Redis 7 药品缓存 + ECharts 风险驾驶舱**；支持高危 fail-closed 门禁（`CRITICAL > UNKNOWN > HIGH > MEDIUM > LOW`）、医生填写复核理由两阶段确认落库，并在前端展示 4 节点轨迹与患者用药指导；**中医药药典 RAG 融合**：`ai-rag-sidecar:8121` 提供《中国药典》2025 年版一部 613 味饮片 / 7,408 章节语料（`BM25_ONLY` / `HYBRID_RRF`），内置 16 味中药饮片（`MED-TCM-001..016`）与 2 套处方模板（`TPL-TCM-COUGH` / `TPL-TCM-HEAT`）及药房库存，以确定性十八反规则（`TCM-DDI-001` 川贝母+炮附片、`TCM-DDI-002` 法半夏+炮附片，均为 `CRITICAL`）为唯一安全真相源；手动 / 模板 / AI 三入口处方共用同一套规则与药典引证，多角色药典专论抽屉（`HerbMonographDrawer.vue`）按角色展示差异化章节，纯西药处方零污染、不调用该侧车；
- **T4-2 实时合理用药 CDSS 引擎 + 时间药理学 24h 自动错峰排程**：零外部大模型 Token 消耗、零数据库迁移、零新增依赖；基于院内 49 种在库标准药品与 `DS-DDI-001..010` / `CAT-DDI-001..005` / `TCM-DDI-001..002` 确定性规则库，提供 `POST /api/prescriptions/cdss/preview`（编辑态实时预览）与 `GET /api/prescriptions/{prescriptionId}/cdss`（已保存处方只读分析，患者端返回物理字段隔离的 `PatientCdssTimelineResponse` 零泄露医生审方明细）；支持 5 维安全校验（西药 DDI、中药显式炮制映射十八反、同类重复、西药/中药双轨日剂量、服务端可信患者档案过敏三态与冻结参考日年龄）、严格四态模型（`PASS / WARN / FAIL / UNASSESSABLE`，未评估维度不给假满分）与 `06:00–23:30` 自动错峰排程（`≥120m` 吸附/抗酸/活菌避让与越日 `UNRESOLVED` 防护）；前端懒加载 `PrescriptionCdssDrawer.vue` 呈现 ECharts 5 维雷达图 + 固定坐标安全关系图 + 24h 甘特刻度时间轴与一键复制患者服药时间表；
- **T4-3 智能病历 Agent**：8 字段病历契约与 `clearFields` 显式清空；动态规则接口 `GET /api/ai/agent/medical-record/rules` 与书写意图冲突复核（否定语境不误判，已归档就诊跳过规则复核）；字段级来源依据 `fieldEvidence` 与质控安检 `qualityIssues`（8 字段字符 / UTF-8 字节上限，草稿超限按码点截断并记录 `TOO_LONG`、确认提交超限返回 400；审计副本另有 60KB UTF-8 持久化守卫，不影响 HTTP 完整响应）；`DIRECT_TOOL` 确定性受审计确认与版本化归档；只读归档状态回查 `GET /api/medical-records/visit-cases/{visitCaseId}/archive-status`；前端差异对比复核弹窗（`MedicalRecordReviewDialog.vue`）与 Vitest 单测。
- **T4-3 轻量临床知识图谱 + ICD-10 候选编码（确定性 GraphRAG）**：零外部大模型 Token 消耗、零数据库改动、零新增依赖；内置 11 科室 **42 条高频 ICD-10 标准化词典**（`ICD10-CLINICAL-42-V1`），提供 `GET /api/medical-records/{recordId}/clinical-graph`（已保存/已归档病历）与 `POST /api/medical-records/clinical-graph/preview`（草稿实时预览）两个只读接口；严格遵循 F05 边界（仅从医生诊断生成候选编码并标注“需医生确认，不自动写入病历”），支持分句级否定/转折/不确定语义分离与保守逻辑冲突检测（如“无发热 + 体温≥37.3℃”检出 `CONFLICT_FEVER_CONTRADICTION`，慢病达标零误报），患者访问按白名单重建响应隐藏医生内部质控字段；前端懒加载 `ClinicalKnowledgeGraphDrawer.vue`（按需注册 `echarts/core` `GraphChart`、固定 5 列确定性布局、非 HTTPS 复制回退与跨患者状态隔离）。
- **病历 MD5 完整性校验**：病例首页提供“MD5 完整性校验”按钮，调用 `GET /api/medical-records/{recordId}/integrity` 返回核心 8 字段的 MD5 摘要与校验时间，权限与病历详情一致（患者本人/接诊医生/管理员）。

### 4.5 医技检查检验、处置治疗与药房闭环
- **医技端**：`EXAMINATION` 与 `LAB_TEST` 任务采样/接收/执行、AI 初步报告与影像分析、医生人工复核及最终报告回流；队列页支持**AI 智能分诊排序**（急症 > 高优 > 空腹 > 常规，再按等待时长与原始顺序），医生检验结果页提供 **ECharts 检验指标趋势折线图**与“导出 PDF 报告”（浏览器打印/另存为 PDF）；
- **处置端**：治疗任务接收、执行记录、纠错与人工复核；
- **药房端**：已支付处方自动生成发药单，支持备药、发药扣减库存、退药申请与**收费退费终态事件驱动自动完成退药并回滚库存**。

### 4.6 AI 平台治理、MCP 服务与可观测性大盘
- **Prompt & RAG 知识库治理**：Prompt 模板创建/发布/回滚/禁用；知识文档导入、Chunk 切分、Embedding 任务执行、向量索引激活与 RAG 检索命中审计；
- **中医药药典 RAG 只读查询**：`GET /api/ai/rag/medicines/{medicineId}/monograph` 按角色返回差异化药典章节（接口缺省：医生「注意」「用法与用量」，药师「贮藏」「性状」「鉴别」；前端抽屉另按预设显式指定章节），`GET /api/ai/rag/status` 供 `ADMIN`/`ROOT` 查看 `enabled`/`status`/`retrievalMode`/`corpusVersion`/`herbCount`/`sectionCount`/`bgeLoaded`；侧车关闭或不可用时返回 `available=false` 而非 500。普通处方审方（`PRESCRIPTION_REVIEW`）经 `PrescriptionReviewEnricher` 注入同一套十八反规则与药典引证，门诊初诊辅助（`DIAGNOSTIC_ASSIST`）的 `ragEvidences` 最多 3 条、单条 ≤ 600 字符；
- **Spring AI MCP Server**：开启 `MCP_SERVER_ENABLED=true` 后在 `/mcp` 提供 Streamable HTTP 协议的 4 个只读医疗工具，并通过 `GET /api/ai/mcp/tools` 供管理端查看；
- **Apache ECharts AI 运营驾驶舱**：管理员专属页面（`/app/admin-ai-ops-dashboard`），实时展示 AI 总调用量、Spring AI 占比、降级率、RAG 命中率、场景调用分布、处方风险拦截分布、科室分布、Resilience4j 熔断/限流实时状态与 MCP 工具清单，并支持一键切换“演示预览”模式；
- **AI 医疗业务异常检测**：`GET /api/ai/ops/anomaly-detection` 仅 `ADMIN`/`ROOT` 可访问，聚合 AI 调用降级率、失败率、处方高危拦截与熔断器状态，返回 `LOW/MEDIUM/HIGH` 总体风险与可机读证据；驾驶舱新增异常检测卡片；
- **运维事件中心与 Prometheus/Grafana**：`ops-service` 聚合全链路 Outbox/Inbox/Dead-Letter 事件并支持重放与跳过；Prometheus + Grafana 呈现微服务 QPS、P95/P99 延迟、JVM、HikariCP 与 AI 指标曲线。

### 4.7 HarmonyOS 鸿蒙端与 KingbaseES 适配
- **HarmonyOS 模块**（`frontend/harmony/CloudClinicHarmonyModule`）：支持患者登录、AI 预问诊分诊、排班挂号、候诊时间线及桌面万能卡片（`ClinicCardWidget.ets`）；
- **KingbaseES V8 适配**（`backend-services/database/kingbase`）：提供建表/种子/CRUD SQL 与独立演示服务（`/api/kingbase/visit-records` 与 `kingbase-visit-records.html`）。

### 4.8 院内 3D 智能导航与全院数字孪生（Three.js + 临床 AI 调度）
以北京协和医院东单院区新门急诊楼及手术科室楼（B1–8F，64 节点 / 82 条边 / 9 层）为原型，作为可插拔子模块（`useHospitalNavigation.ts`）无缝融入患者全流程诊疗（挂号 → 候诊 → 多项检查 → 取药），详见 [docs/HOSPITAL_3D_NAVIGATION_DESIGN.md](docs/HOSPITAL_3D_NAVIGATION_DESIGN.md)：
- **临床医学硬约束 + 双目标 AI 调度**：内置空腹优先（`FASTING_FIRST`）、憋尿窗口穿插（`BLADDER_FILL`）、造影剂互斥（`CONTRAST_AFTER_BLOOD`）先验图；支持「我很忙（少排队省时）」与「我很累（少走路少跨层）」双模式，引入在途负荷预测（`enRouteCount`）实现防“羊群效应”全院削峰填谷，并提供前方排队 `≤2` 人的防过号预警与一键折返保顺位；
- **低成本室内定位与高拟真第一人称 3D 体验**：采用 BLE 5.0 信标 + 手机 IMU（PDR）融合思路，首创**扫码报到即定位锚点（零误差纠偏 `0.0m`）**消除惯导累积漂移；Three.js 建筑级日光建模（含写实不锈钢电梯门/LED 梯显与无穿墙走廊贴地箭标）配合虚拟游戏摇杆、惯性墙体滑动防穿墙、可行走中庭扶梯斜坡物理与自然步速逐站平滑自动导航（`/nav-demo`）；
- **有温度的人文细节**：无障碍模式在 A* 底层硬过滤所有扶梯边（100% 纯直梯）并接入 Web Speech API 中文语音播报；支持「顺路找（卫生间/饮水处/取报告机/轮椅借用）」临时绕行与到达自动回接主线；支持**家属陪诊只读实时同步视角**（`/nav-demo?companion=1`）；
- **管理员端浅色医疗风 3D 数字孪生大屏**（`/app/admin-hospital-twin` & `/nav-demo?tab=admin`）：以 3D 人形标记实时追踪 52 名不同偏好患者与 24 名在岗医护（点击人物可查账号、任务去向并高亮无穿墙路线），提供 08:30 / 10:15 / 11:30 潮汐高峰工况推演、楼层人流热力光晕层、院内急救绿色通道一键清道、科室停诊演练及 AI 均衡 Before/After 量化对比，并通过 `BroadcastChannel` + `localStorage` 实现三端实时联动。

### 4.9 安全治理、隐私保护与数据完整性
- **认证与越权防护**：Spring Security + JWT + BCrypt；网关剥离伪造身份头并阻断 `/api/internal/**`；服务层按角色与数据归属校验（患者本人、医生本人接诊、管理员全局）；详见 [SECURITY_GOVERNANCE_REPORT.md](docs/deliverables/SECURITY_GOVERNANCE_REPORT.md)。
- **敏感数据脱敏**：`SensitiveDataMasker` 统一处理手机号、证件号、姓名；AI 工具审计与前端摘要展示均脱敏。
- **完整性、加密与异常检测**：`ContentDigestUtil`（MD5 指纹）、`AesGcmPayloadCipher`（AES-256-GCM 工具，当前未默认启用业务字段加密）、`AiOpsDashboardService`（医疗业务异常检测）。
- **密钥治理**：`JWT_SIGNING_SECRET`/`SERVICE_TOKEN_SECRET` 必须为 32 字节以上随机值，空值/短值/示例值会在启动期被 `SecuritySecretPolicy` 拒绝；仓库不提交真实密钥。
- **安全测试**：相关 5 个后端模块（common-lib-core / auth / patient / medical-record / ai）合计 356 项测试与前端 71 项 Vitest 全部通过，覆盖脱敏、MD5、AES-GCM、登录锁定、安全策略接口、越权拒绝与异常检测。

---

<a id="sec-5"></a>
## 5. 安装部署指南

### 5.1 环境要求

- **Docker 24+ & Docker Compose v2**（推荐一键部署）
- 本地开发/构建需：JDK 17、Maven 3.9+、Node.js 20+（E2E 脚本推荐 Node 24+）、Python 3.11+（侧车本地调试）
- 可选：DevEco Studio（HarmonyOS）、KingbaseES V8（国产数据库示例）

### 5.2 配置环境变量

```bash
git clone https://github.com/SWT2-2/MedicalHealth.git
cd MedicalHealth
cp .env.example .env
```

生成随机 32 字节内部密钥并填入 `.env`（`JWT_SIGNING_SECRET` 与 `SERVICE_TOKEN_SECRET` 不能为空或使用弱口令，否则服务会拒绝启动）：

```bash
openssl rand -hex 32   # 分别生成两个不同密钥
```

核心环境变量说明：

| 变量 | 说明 | 默认值 |
| :--- | :--- | :--- |
| `JWT_SIGNING_SECRET` / `SERVICE_TOKEN_SECRET` | **必填**，JWT 与服务间令牌签名密钥（≥ 32 字节随机值） | 空（必填） |
| `MYSQL_ROOT_PASSWORD` / `MYSQL_PORT` | MySQL 密码与宿主机映射端口（容器内网固定 `3306`） | `root` / `3306` |
| `REDIS_PASSWORD` / `REDIS_PORT` / `REDIS_ENABLED` | Redis 密码、宿主机映射端口（容器内网固定 `6379`）与缓存开关 | `cloudclinic_redis` / `6379` / `true` |
| `GATEWAY_PORT` / `FRONTEND_PORT` | 宿主机暴露的网关与前端端口 | `8080` / `5173` |
| `CLOUDCLINIC_AI_DEEPSEEK_ENABLED` | 是否启用 DeepSeek 大模型调用（未配 Key 时自动走降级兜底） | `true` |
| `DEEPSEEK_API_KEY` | DeepSeek API Key（仅存于本地 `.env`，切勿提交仓库） | 空 |
| `DEEPSEEK_MODEL` | DeepSeek 模型名（如 `deepseek-chat`、`deepseek-flash`） | `deepseek-chat` |
| `DEEPSEEK_THINKING_ENABLED` | 可选思考链开关；设为 `false` 可关闭 `deepseek-flash` 默认思考链以加速响应 | 空（按模型默认） |
| `LANGCHAIN_SIDECAR_ENABLED` | 是否启用 Python LangGraph 4 节点分诊侧车 | `false` |
| `RAG_SIDECAR_ENABLED` | 是否启用中医药药典 RAG 侧车（`ai-rag-sidecar:8121`，随 `sidecar` Profile 启动） | `false` |
| `RAG_SIDECAR_URL` | 药典 RAG 侧车地址（Compose 内默认 `http://ai-rag-sidecar:8121`；本地直连默认 `http://127.0.0.1:8121`） | `http://ai-rag-sidecar:8121` |
| `RAG_BGE_MODEL_PATH` | 可选本地 BGE 模型目录；非空且已安装 `sentence-transformers` 时启用 `HYBRID_RRF`，否则保持 `BM25_ONLY` | 空（纯 BM25） |
| `MCP_SERVER_ENABLED` | 是否启用 Spring AI MCP Server (`/mcp`) | `false` |
| `OPENAPI_ENABLED` | 是否暴露 Knife4j / OpenAPI 聚合文档 (`/doc.html`) | `false` |

### 5.3 Docker Compose 一键部署

**方式 A：标准业务栈启动**（MySQL + Redis + 15 个 Java 微服务 + Vue 前端，共 18 个容器）

```bash
docker compose up -d --build
```

**方式 B：完整全栈演示模式**（含 Python LangGraph 侧车 + 中医药药典 RAG 侧车 + Spring AI MCP Server + Prometheus + Grafana，共 22 个容器）

```bash
LANGCHAIN_SIDECAR_ENABLED=true RAG_SIDECAR_ENABLED=true MCP_SERVER_ENABLED=true \
  docker compose --profile monitoring --profile sidecar up -d --build
```

**方式 C：追加可选 Nacos 2.3.2**（默认业务栈不依赖 Nacos；当前服务仍使用静态服务地址，详见 [NACOS_DEPLOYMENT.md](docs/deliverables/NACOS_DEPLOYMENT.md)）

```bash
docker compose --profile nacos up -d --build
# 或仅启动 Nacos 容器：docker compose --profile nacos up -d nacos
```

**方式 D：全部一起启动**（标准栈 + `sidecar` + `monitoring` + `nacos`，共 23 个容器）

```bash
LANGCHAIN_SIDECAR_ENABLED=true RAG_SIDECAR_ENABLED=true MCP_SERVER_ENABLED=true \
  docker compose --profile monitoring --profile sidecar --profile nacos up -d --build
```

查看状态与访问入口：

```bash
docker compose --profile monitoring --profile sidecar --profile nacos ps
```

- **Web 前端**：http://localhost:5173
- **API 网关**：http://localhost:8080（开启 `OPENAPI_ENABLED=true` 后可访问 http://localhost:8080/doc.html ）
- **Python LangGraph 侧车健康检查**：http://localhost:8120/health
- **中医药药典 RAG 侧车健康检查**：http://localhost:8121/health（返回 `retrievalMode`、`corpusVersion`、`herbCount`、`sectionCount`、`bgeLoaded`）
- **Prometheus**：http://localhost:9090
- **Grafana**：http://localhost:3000（默认账号 `admin` / `cloudclinic_grafana`）
- **Nacos 控制台（可选）**：http://localhost:8848/nacos/（`nacos` Profile；未开启鉴权时应仅用于本机演示）

停止或清空数据重建：

```bash
docker compose --profile monitoring --profile sidecar --profile nacos down      # 停止容器（保留数据卷）
docker compose --profile monitoring --profile sidecar --profile nacos down -v   # 清空 MySQL 卷彻底冷重建
```

### 5.4 本地开发构建

```bash
# 后端全量 18 模块测试（含 Enforcer 检查）
mvn -B -f backend-services/pom.xml test

# 前端安装依赖、类型检查与生产构建
npm --prefix frontend ci && npm --prefix frontend run build

# 前端 Vitest 单测（10 个测试文件 / 76 tests，happy-dom + @vue/test-utils）
npm --prefix frontend test

# 前端本地开发服务器
npm --prefix frontend run dev -- --host 0.0.0.0 --port 5173

# Python LangGraph 侧车单元测试（推荐使用独立 venv 或 Docker 容器）
pip install -r ai-langchain-sidecar/requirements.txt -r ai-langchain-sidecar/requirements-dev.txt
pytest -q ai-langchain-sidecar/tests

# 中医药药典 RAG 侧车单元测试（42 passed，完全离线）
pip install -r ai-rag-sidecar/requirements-dev.txt
pytest -q ai-rag-sidecar/tests
```

> 说明：演示环境默认启用 `auth-service` 种子演示账号（密码均为 `password`）；生产或公网部署请设置 `SPRING_PROFILES_ACTIVE=prod` 以自动锁定演示账号。HarmonyOS 与 KingbaseES 模块分别位于 `frontend/harmony/CloudClinicHarmonyModule` 与 `backend-services/database/kingbase`。

---

<a id="sec-6"></a>
## 6. 演示账号与核心体验路径

访问 `http://localhost:5173`，登录页支持角色切换，演示账号统一密码为 `password`：

| 角色 | 账号 | 密码 | 主要工作台 |
| :--- | :--- | :--- | :--- |
| 患者端 | `patient_demo`（或自行注册） | `password` | 患者门户、AI 智能分诊挂号、费用与病历查看 |
| 挂号收费员 | `cashier_demo` | `password` | 窗口挂号/退号、统一收费、退费审批、发票与日结 |
| 门诊医生 | `doctor_resp_demo` / `doctor_demo` | `password` | 候诊队列、病历首页、检查/检验/处置开单、AI 处方与 AI 病历归档 |
| 检查医生 | `exam_doctor_demo` | `password` | 检查申请执行、AI 影像分析与报告复核回流 |
| 检验医生 | `lab_doctor_demo` | `password` | 检验采样/执行、AI 初步报告与最终结果回流 |
| 处置医生 | `treatment_demo` | `password` | 处置任务执行、记录纠错与人工复核 |
| 药房药师 | `pharmacy_demo` | `password` | 备药发药、退药与库存回滚、药库管理 |
| 系统管理员 | `admin_demo` | `password` | 基础字典、排班与 AI 排班、RBAC 权限、RAG 知识库、Prompt 治理、运维事件中心、**AI 运营驾驶舱** |

---

<a id="sec-7"></a>
## 7. 自动化测试与全链路验证

项目提供从单元/切片测试到真环境 0-Mock 端到端回归的完整验证体系：

当前测试基线：

| 范围 | 自动化测试基线 |
| :--- | :--- |
| `common-lib-core` | 29 tests（脱敏、MD5、AES-GCM、密钥策略等） |
| `auth-service` | 94 tests（验证码、登录锁定、JWT/RBAC、安全策略接口等） |
| `patient-service` | 39 tests（含脱敏投影与越权拒绝） |
| `ai-service` | 156 tests（含异常检测、AI 驾驶舱、MCP、侧车熔断） |
| `medical-record-service` | 38 tests（含病历完整性校验与越权拒绝） |
| `prescription-service` | 34 tests |
| `ai-rag-sidecar` | 42 pytest（离线，`TestClient`） |
| `ai-langchain-sidecar` | pytest（导诊与处方安全两个 LangGraph 4 节点状态图） |
| 前端 | Vitest 9 个测试文件 / 71 tests（`npm --prefix frontend test`） |
| 端到端 | `scripts/e2e-business-verify.mjs` 29 项真实 0-Mock E2E 校验 + `scripts/smoke-swt3-agents.sh` 三分支 Smoke |

```bash
# 1. 后端 18 个 Maven 模块全量单测与 Enforcer 校验
mvn -B -f backend-services/pom.xml test

# 1.1 安全治理相关 5 个模块回归（common-lib-core / auth / patient / medical-record / ai）
mvn -B -f backend-services/pom.xml -pl common-lib-core,auth-service,patient-service,medical-record-service,ai-service -am test

# 2. 前端依赖、TypeScript 类型检查、Vitest 单测与 Vite 生产构建
npm --prefix frontend ci
npm --prefix frontend test            # Vitest 9 个文件 / 71 tests（happy-dom + @vue/test-utils）
npm --prefix frontend run build       # vue-tsc -b && vite build

# 3. Python 侧车单元测试
pytest -q ai-langchain-sidecar/tests
pytest -q ai-rag-sidecar/tests        # 42 passed

# 4. 全链路真环境 E2E 业务闭环校验（5 大闭环 29 项断言：认证/目录/Redis、门诊黄金主链路、
#    逆向退号与归档保护、真实 DeepSeek + LangGraph 侧车、MCP + AI 驾驶舱 + Prometheus/Grafana）
node scripts/e2e-business-verify.mjs --dry-run   # 离线预览测试计划
BASE_URL=http://127.0.0.1:8080 node scripts/e2e-business-verify.mjs

# 5. SWT3 三大 AI Agent 两阶段确认冒烟脚本（三分支，可按需跳过）
bash scripts/smoke-swt3-agents.sh --dry-run
bash scripts/smoke-swt3-agents.sh --skip-triage --skip-prescription   # 只跑 T4-3 病历分支

# 6. 性能压测（可选，需本机安装 k6；完整参数与 WebRunner 口径见性能报告）
BASE_URL=http://127.0.0.1:8080 AI_MODE=DEGRADED \
  PATIENT_TOKEN="$PATIENT_TOKEN" DOCTOR_TOKEN="$DOCTOR_TOKEN" VISIT_CASE_ID=123 \
  k6 run scripts/perf/swt3-load-test.js
```

---

<a id="sec-8"></a>
## 8. 注意事项

- 请勿将 `.env`、个人 API Key、本地数据库密码或构建产物（`target/`、`node_modules/`、`dist/`、`__pycache__/`）提交到 Git 仓库。
- 若宿主机 `3306`/`6379`/`8080`/`5173` 端口被占用，可直接在 `.env` 中修改 `MYSQL_PORT`、`REDIS_PORT`、`GATEWAY_PORT`、`FRONTEND_PORT`，容器内网通信不受影响。
- 未配置 `DEEPSEEK_API_KEY` 时，AI 场景会自动降级为确定性规则兜底，保证主业务链路可用；演示真实大模型调用与 LangGraph `mode=LLM` 时请在 `.env` 中配置有效 Key。
- 中医药药典 RAG 侧车默认关闭（`RAG_SIDECAR_ENABLED=false`）；启用时需用 `--profile sidecar` 启动 `ai-rag-sidecar`，并让 `ai-service` 的 `RAG_SIDECAR_URL` 指向 `http://ai-rag-sidecar:8121`（本地直连为 `http://127.0.0.1:8121`）。侧车未启用或不可用时，处方助手与普通处方审方按“无药典引证”优雅降级，不影响主流程。
- Nacos 为可选基础设施，默认 `docker compose up` 不会启动；当前 Java 服务尚未引入 Nacos 客户端依赖，仍通过环境变量直连。接入步骤、鉴权与持久化示例见 [NACOS_DEPLOYMENT.md](docs/deliverables/NACOS_DEPLOYMENT.md)。
- 安全治理默认启用 Redis 登录防爆破：同一用户名连续 10 次密码错误会锁定 5 分钟；数据库账号连续 5 次失败会被置为 `LOCKED`，演示时请勿反复用错误密码测试演示账号。
- AES-256-GCM 工具类与安全策略接口已交付，但业务字段加密尚未默认启用；启用需自行设计密钥管理与历史数据迁移方案。
