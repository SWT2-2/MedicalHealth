# MedicalHealth CloudClinic 智慧门诊医疗平台

开源仓库地址：https://github.com/SWT2-2/MedicalHealth

MedicalHealth CloudClinic 是一个面向门诊诊疗全流程的微服务智慧医疗平台，覆盖**患者预问诊与自助挂号、窗口挂号收费、门诊医生接诊、检查检验、处置治疗、处方审核、药房发药退药、病历生成归档、AI 运营驾驶舱与微服务可观测性治理**全链路，面向课程评审、系统演示与工程交接。

相关文档：

- 修复记录：[FIXES_APPLIED.md](FIXES_APPLIED.md)
- 待处理清单：[PENDING_FIXES.md](PENDING_FIXES.md)
- 技术栈升级方案：[docs/TECH_STACK_UPGRADE_PLAN.md](docs/TECH_STACK_UPGRADE_PLAN.md)
- 院内 3D 智能导航与数字孪生设计说明：[docs/HOSPITAL_3D_NAVIGATION_DESIGN.md](docs/HOSPITAL_3D_NAVIGATION_DESIGN.md)

---

## 1. 项目简介

系统围绕医院门诊真实业务闭环设计，采用**前后端分离 + Java 微服务 + Python AI 侧车异构架构**：

- **业务闭环完整**：完整打通「患者预问诊 → 挂号/缴费 → 候诊叫号 → 医生接诊/初诊/诊断 → 开立检验/检查/治疗/处方 → 统一收费/退费/日结 → 医技报告回流 & 治疗执行 → 药房配发/退药回滚库存 → 病历归档 → 患者门户与实时通知」正向与逆向全链路。
- **异构 AI 智能体架构**：集成 **Spring AI 1.1.8（原生 Tool Calling + 两阶段人工确认）**、**Python FastAPI + LangChain / LangGraph 4 节点分诊状态图侧车**、**中医药药典 RAG 侧车（《中国药典》2025 年版一部，`ai-rag-sidecar:8121`）**、**Spring AI MCP Server（Streamable HTTP `/mcp`）**、**知识库 RAG（分块/向量化/索引治理）**、**Prompt 版本治理** 与 **SSE 流式响应**。
- **微服务高可用与可观测性**：集成 **Redis 7** 分布式缓存、**Resilience4j** 熔断与限流、**Outbox / Inbox** 最终一致性事件补偿、**Micrometer + Prometheus + Grafana** 指标监控大盘，以及基于 **Apache ECharts** 的管理员 **AI 运营驾驶舱**。
- **多端与国产化扩展**：包含 **HarmonyOS ArkTS** 患者挂号模块与万能卡片，以及 **KingbaseES V8** 国产数据库适配示例。

---

## 2. 全景技术栈一览

| 层次 | 核心技术与版本 | 在本项目中的实际落地 |
| :--- | :--- | :--- |
| **后端微服务框架** | Java 17、Spring Boot `3.5.15`、Spring Cloud `2025.0.3`（Gateway WebFlux）、Spring Data JPA / Hibernate `6.6`、Spring Security | 18 个 Maven 模块（14 个业务 WebMVC 微服务 + 1 个响应式 API 网关 + 2 个公共基础库 + 聚合根 POM），统一 JWT 鉴权、服务间 `ServiceToken` 与细粒度 RBAC |
| **数据存储与迁移** | MySQL `8.0`、Flyway、HikariCP、KingbaseES V8（适配示例） | 按业务域拆分独立 Schema（`his_auth`、`his_catalog`、`his_registration`、`his_ai` 等），Flyway 自动管理表结构与种子数据 |
| **分布式缓存** | Redis `7`（Spring Data Redis + Lettuce） | 登录图形验证码存储、网关/认证账号 `tokenVersion`/`permissionsVersion` 热校验、目录服务高频读写 Cache-Aside 缓存与自动失效、故障降级回源 MySQL |
| **AI 编排与大模型** | Spring AI `1.1.8`、DeepSeek API（OpenAI 兼容协议，支持 `deepseek-chat` / `deepseek-flash` 及 `DEEPSEEK_THINKING_ENABLED` 开关） | 三大临床 Agent（分诊挂号 T4-1、处方审核 T4-2、病历归档 T4-3）、原生 Tool Calling 与审计追踪、两阶段 `PendingAction` 人工确认机制、知识库 RAG、Prompt 版本管理、SSE 流式对话 |
| **异构 AI 侧车** | Python `3.11`、FastAPI、Uvicorn、LangChain、LangGraph、Pydantic v2 | `ai-langchain-sidecar/` 独立容器，内置**导诊**（`collect_intent → symptom_analyze → dept_route → safety_check`）与**处方安全审核**（`collect_context → ddi_allergy_screen → dosage_llm_review → risk_gate`）双 4 节点 `StateGraph`，含分句级临床过敏否定词解析、红旗/高危拦截与确定性降级兜底 |
| **中医药药典 RAG 侧车** | Python `3.11`、FastAPI、Uvicorn、BM25（可选本地 BGE 向量 + RRF 融合） | `ai-rag-sidecar/` 独立容器（宿主机 `:8121`，`profiles: ["sidecar"]`），内置《中国药典》2025 年版一部 **613 味饮片 / 7,408 章节**结构化语料，默认 `BM25_ONLY`、可选 `HYBRID_RRF`；只读返回可引证药典原文，`ai-service` 经 Resilience4j `ragSidecar` 熔断/限流调用，纯西药处方零调用 |
| **AI 协议标准化** | Spring AI MCP Server `1.1.8`（`protocol: STREAMABLE`，端点 `/mcp`） | 面向内部可信客户端暴露 4 个严格只读临床工具（`listDepartments`、`searchMedicines`、`checkDrugInteractions`、`resolveClinicalRule`），并由角色 RBAC 保护 |
| **高可用与容错治理** | Resilience4j `2.2.0`（`@CircuitBreaker` + `@RateLimiter`）、Spring AOP、Outbox/Inbox 模式、幂等拦截（`Idempotency-Key`） | 保护 DeepSeek 大模型与 LangGraph 侧车调用，自动熔断/限流并优雅降级；跨服务写操作通过 Outbox/Inbox + 死信重放保障最终一致性 |
| **可观测性与监控** | Spring Boot Actuator、Micrometer、Prometheus `v2.55.1`、Grafana `11.3.1` | 7 个核心微服务内部暴露 `/actuator/prometheus`，自动挂载 `cloudclinic-overview.json` 大盘，监控 HTTP QPS/P95/P99、JVM、HikariCP、Resilience4j 与 `cloudclinic_ai_calls_total` |
| **Web 前端与可视化** | Vue `3.5`、TypeScript `6`、Vite `8`、Pinia `3`、Vue Router `4`、Element Plus `2.14`、Apache ECharts `5.6`、Three.js `0.187`、Axios、Nginx | 角色化动态菜单与 15+ 业务工作台、WebSocket 实时站内通知、SSE 流式渲染、AI 工具调用轨迹面板、管理员 **AI 运营驾驶舱**（6 KPI + 4 响应式 ECharts 图表），以及**院内 3D 智能导航与实景数字孪生子系统** |
| **移动端与鸿蒙** | HarmonyOS ArkTS（Stage 模型 + 万能卡片） | `frontend/harmony/CloudClinicHarmonyModule` 患者登录、AI 预问诊、挂号、候诊时间线与桌面卡片 |
| **容器化与工程质量** | Docker、Docker Compose v2（多 Profile 编排）、Maven Enforcer、JUnit 5 / Mockito、`pytest`、Vitest、Node 24 E2E 套件 | 一键启动标准/完整演示栈；Maven Enforcer 依赖收敛检查；全链路 0-Mock 自动化业务回归脚本 `scripts/e2e-business-verify.mjs`（29 项校验） |

---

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
├── scripts/                          全链路 E2E 校验、AI Agent 冒烟与交付物打包脚本
│   ├── e2e-business-verify.mjs       全链路 5 大闭环 29 项 0-Mock 业务自动化验证脚本
│   └── smoke-swt3-agents.sh          T4-1/T4-2/T4-3 AI Agent 两阶段闭环冒烟脚本（三分支，可按需跳过）
├── docs/                             架构、设计、技术栈升级与测试规范文档
├── docker-compose.yml                根目录一键部署入口（支持 monitoring / sidecar Profile）
└── .env.example                      环境变量配置模板
```

### 3.2 服务与基础设施端口一览

完整演示栈（`--profile monitoring --profile sidecar`）共 **22 个容器**：标准业务栈 18 个（MySQL + Redis + 15 个 Java 微服务 + Vue 前端），追加 `sidecar` Profile 的 2 个 Python 侧车（`ai-langchain-sidecar:8120`、`ai-rag-sidecar:8121`）与 `monitoring` Profile 的 2 个监控组件（`prometheus:9090`、`grafana:3000`）。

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
| `grafana` | 3000 | `3000` (`monitoring` Profile) | 预配置数据源与 `CloudClinic HIS Overview` 监控大盘 |

---

## 4. 核心功能模块

### 4.1 认证、角色与权限治理
- 图形验证码挑战、员工/患者登录、Token 刷新与登出；
- 内置 8 类业务角色：`ADMIN`、`CASHIER`、`DOCTOR`、`EXAM_DOCTOR`、`LAB_DOCTOR`、`TREATMENT`、`PHARMACY`、`PATIENT`；
- 细粒度菜单与按钮级权限（`permissionsVersion` 驱动前端实时同步），接入 Redis 7 加速版本校验。

### 4.2 患者门户与智能导诊
- 患者注册、档案与过敏史/既往史维护、自助挂号/退号、费用支付、检查检验报告/处方/发药状态/归档病历回看；
- **T4-1 智能分诊 Agent**：患者描述症状后，联动 Spring AI Tool Calling 与 Python LangGraph 4 节点状态图（`collect_intent → symptom_analyze → dept_route → safety_check`），识别红旗急诊症状、推荐科室与实时可用排班，并通过两阶段 `PendingAction` 确认生成真实挂号单。

### 4.3 窗口挂号、收费与财务闭环
- 窗口建档与代挂号、退号号源自动释放与退款联动；
- 挂号费/检查检验费/处置费/处方费统一收费、退费申请与复核审批/拒绝/人工关闭、发票开具与补打、门诊日结。

### 4.4 门诊医生工作站与 AI 临床助手
- 候诊队列管理（叫号、过号跳过、重呼、接诊、完诊）与门诊病历首页聚合视图；
- 初诊记录、诊断录入、检验/检查/治疗医嘱确认与结果回看；
- **T4-2 智能处方 Agent（全技术栈旗舰模块）**：融合 **Spring AI 1.1.8 Tool Calling + Python FastAPI/LangGraph 4 节点处方安全状态图 + 确定性 DDI/过敏临床规则引擎 + 独立 Resilience4j `langchainSidecarPrescription` 熔断限流 + Spring AI MCP 3 大处方工具 + Redis 7 药品缓存 + ECharts 风险驾驶舱**；支持高危 fail-closed 门禁（`CRITICAL > UNKNOWN > HIGH > MEDIUM > LOW`）、医生填写复核理由两阶段确认落库，并在前端展示 4 节点轨迹与患者用药指导；**中医药药典 RAG 融合**：`ai-rag-sidecar:8121` 提供《中国药典》2025 年版一部 613 味饮片 / 7,408 章节语料（`BM25_ONLY` / `HYBRID_RRF`），内置 16 味中药饮片（`MED-TCM-001..016`）与 2 套处方模板（`TPL-TCM-COUGH` / `TPL-TCM-HEAT`）及药房库存，以确定性十八反规则（`TCM-DDI-001` 川贝母+炮附片、`TCM-DDI-002` 法半夏+炮附片，均为 `CRITICAL`）为唯一安全真相源；手动 / 模板 / AI 三入口处方共用同一套规则与药典引证，多角色药典专论抽屉（`HerbMonographDrawer.vue`）按角色展示差异化章节，纯西药处方零污染、不调用该侧车；
- **T4-3 智能病历 Agent**：8 字段病历契约与 `clearFields` 显式清空；动态规则接口 `GET /api/ai/agent/medical-record/rules` 与书写意图冲突复核（否定语境不误判，已归档就诊跳过规则复核）；字段级来源依据 `fieldEvidence` 与质控安检 `qualityIssues`（8 字段字符 / UTF-8 字节上限，草稿超限按码点截断并记录 `TOO_LONG`、确认提交超限返回 400；审计副本另有 60KB UTF-8 持久化守卫，不影响 HTTP 完整响应）；`DIRECT_TOOL` 确定性受审计确认与版本化归档；只读归档状态回查 `GET /api/medical-records/visit-cases/{visitCaseId}/archive-status`；前端差异对比复核弹窗（`MedicalRecordReviewDialog.vue`）与 Vitest 单测。

### 4.5 医技检查检验、处置治疗与药房闭环
- **医技端**：`EXAMINATION` 与 `LAB_TEST` 任务采样/接收/执行、AI 初步报告与影像分析、医生人工复核及最终报告回流；
- **处置端**：治疗任务接收、执行记录、纠错与人工复核；
- **药房端**：已支付处方自动生成发药单，支持备药、发药扣减库存、退药申请与**收费退费终态事件驱动自动完成退药并回滚库存**。

### 4.6 AI 平台治理、MCP 服务与可观测性大盘
- **Prompt & RAG 知识库治理**：Prompt 模板创建/发布/回滚/禁用；知识文档导入、Chunk 切分、Embedding 任务执行、向量索引激活与 RAG 检索命中审计；
- **中医药药典 RAG 只读查询**：`GET /api/ai/rag/medicines/{medicineId}/monograph` 按角色返回差异化药典章节（接口缺省：医生「注意」「用法与用量」，药师「贮藏」「性状」「鉴别」；前端抽屉另按预设显式指定章节），`GET /api/ai/rag/status` 供 `ADMIN`/`ROOT` 查看 `enabled`/`status`/`retrievalMode`/`corpusVersion`/`herbCount`/`sectionCount`/`bgeLoaded`；侧车关闭或不可用时返回 `available=false` 而非 500。普通处方审方（`PRESCRIPTION_REVIEW`）经 `PrescriptionReviewEnricher` 注入同一套十八反规则与药典引证，门诊初诊辅助（`DIAGNOSTIC_ASSIST`）的 `ragEvidences` 最多 3 条、单条 ≤ 600 字符；
- **Spring AI MCP Server**：开启 `MCP_SERVER_ENABLED=true` 后在 `/mcp` 提供 Streamable HTTP 协议的 4 个只读医疗工具，并通过 `GET /api/ai/mcp/tools` 供管理端查看；
- **Apache ECharts AI 运营驾驶舱**：管理员专属页面（`/admin/ai-ops-dashboard`），实时展示 AI 总调用量、Spring AI 占比、降级率、RAG 命中率、场景调用分布、处方风险拦截分布、科室分布、Resilience4j 熔断/限流实时状态与 MCP 工具清单，并支持一键切换“演示预览”模式；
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

---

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

查看状态与访问入口：

```bash
docker compose --profile monitoring --profile sidecar ps
```

- **Web 前端**：http://localhost:5173
- **API 网关**：http://localhost:8080（开启 `OPENAPI_ENABLED=true` 后可访问 http://localhost:8080/doc.html ）
- **Python LangGraph 侧车健康检查**：http://localhost:8120/health
- **中医药药典 RAG 侧车健康检查**：http://localhost:8121/health（返回 `retrievalMode`、`corpusVersion`、`herbCount`、`sectionCount`、`bgeLoaded`）
- **Prometheus**：http://localhost:9090
- **Grafana**：http://localhost:3000（默认账号 `admin` / `cloudclinic_grafana`）

停止或清空数据重建：

```bash
docker compose --profile monitoring --profile sidecar down      # 停止容器（保留数据卷）
docker compose --profile monitoring --profile sidecar down -v   # 清空 MySQL 卷彻底冷重建
```

### 5.4 本地开发构建

```bash
# 后端全量 18 模块测试（含 Enforcer 检查）
mvn -B -f backend-services/pom.xml test

# 前端安装依赖、类型检查与生产构建
npm --prefix frontend ci && npm --prefix frontend run build

# 前端 Vitest 单测（9 tests，happy-dom + @vue/test-utils）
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

## 7. 自动化测试与全链路验证

项目提供从单元/切片测试到真环境 0-Mock 端到端回归的完整验证体系：

当前测试基线：

| 范围 | 自动化测试基线 |
| :--- | :--- |
| `ai-service` | 148 tests |
| `medical-record-service` | 33 tests |
| `prescription-service` | 34 tests |
| `ai-rag-sidecar` | 42 pytest（离线，`TestClient`） |
| `ai-langchain-sidecar` | pytest（导诊与处方安全两个 LangGraph 4 节点状态图） |
| 前端 | Vitest 9 tests（`npm --prefix frontend test`） |
| 端到端 | `scripts/e2e-business-verify.mjs` 29 项真实 0-Mock E2E 校验 + `scripts/smoke-swt3-agents.sh` 三分支 Smoke |

```bash
# 1. 后端 18 个 Maven 模块全量单测与 Enforcer 校验
mvn -B -f backend-services/pom.xml test

# 2. 前端依赖、TypeScript 类型检查、Vitest 单测与 Vite 生产构建
npm --prefix frontend ci
npm --prefix frontend test            # Vitest 9 tests（happy-dom + @vue/test-utils）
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
```

---

## 8. 注意事项

- 请勿将 `.env`、个人 API Key、本地数据库密码或构建产物（`target/`、`node_modules/`、`dist/`、`__pycache__/`）提交到 Git 仓库。
- 若宿主机 `3306`/`6379`/`8080`/`5173` 端口被占用，可直接在 `.env` 中修改 `MYSQL_PORT`、`REDIS_PORT`、`GATEWAY_PORT`、`FRONTEND_PORT`，容器内网通信不受影响。
- 未配置 `DEEPSEEK_API_KEY` 时，AI 场景会自动降级为确定性规则兜底，保证主业务链路可用；演示真实大模型调用与 LangGraph `mode=LLM` 时请在 `.env` 中配置有效 Key。
- 中医药药典 RAG 侧车默认关闭（`RAG_SIDECAR_ENABLED=false`）；启用时需用 `--profile sidecar` 启动 `ai-rag-sidecar`，并让 `ai-service` 的 `RAG_SIDECAR_URL` 指向 `http://ai-rag-sidecar:8121`（本地直连为 `http://127.0.0.1:8121`）。侧车未启用或不可用时，处方助手与普通处方审方按“无药典引证”优雅降级，不影响主流程。
