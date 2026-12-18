# MedicalHealth 轻量高级技术栈扩展需求清单（面向答辩 PPT 与演示加分）

> **当前状态：✅ 全部 4 项技术栈已实施、通过真环境全栈联调验收并推送远程（2026-12-18）**
> - Phase 1（Resilience4j 熔断限流 + Prometheus & Grafana）：`c696259`
> - Phase 2（Python FastAPI + LangChain/LangGraph 4 节点侧车）：`cc34c8b`
> - Phase 3（Spring AI 1.1.8 MCP Server Streamable HTTP `/mcp`）：`a8e6764`
> - Phase 4（Apache ECharts 5.6 AI 运营驾驶舱 + `/api/ai/ops/dashboard`）：`3a6bc4c`
> - 真环境全链路联调与反“假绿”修复（`deepseek-flash` 关闭思考链、侧车 HTTP/1.1、MCP ASYNC 分发、全链路 23 项 E2E 全绿）：`15d32c7` .. `07afe66`

- **基线提交**：`534c67b`（`main` 分支，SWT3-1 全部 6 个 Phase 与 Redis 7 缓存均已完成并通过全仓 18 模块 Maven 测试与前端生产构建）
- **核心原则（硬约束）**：
  1. **轻量外挂、零侵入核心主链路**：不得破坏已验收通过的 T4-1/T4-2/T4-3 Spring AI Tool Calling 闭环、Redis 缓存、JWT/ServiceToken 鉴权及前端三大工作台。
  2. **全部支持开关回退与离线可运行**：新增外部组件（Python 侧车、Prometheus/Grafana）默认有明确开关（默认关闭或优雅降级），确保无外部容器时全仓 `mvn test` 与 `npm run build` 保持 100% 绿灯。
  3. **真实可查、演示直观**：每一项技术栈在代码/配置/UI 中都有真实入口、明确注释与可展示的页面/端点/截图位（同时服务答辩 PPT 与 T10 性能测试报告）。
  4. **工作流要求**：新会话读取本清单后，先制定详细实施计划并**调用 DSH（`dsh-baton`）只读审查直至收敛**，**等待用户批准后**再按 `GEMINI.md` 配合 DSH 分阶段执行并独立验收。

---

## 选定的 4 项轻量高分技术栈组合

### 1. Python FastAPI + LangChain / LangGraph 轻量 AI 编排侧车
- **定位**：新增独立轻量目录 `ai-langchain-sidecar/`（Python 3.11+、FastAPI、LangChain、LangGraph、Dockerfile），实现一个清晰简洁的 `LangGraph StateGraph` 多节点临床导诊/病历质控状态图（如 `collect_intent → symptom_analyze → dept_route → safety_check`），暴露 `GET /health` 与 `POST /v1/langchain/triage-graph`。
- **与 Java 侧轻量衔接**：在 `ai-service` 新增开关配置 `cloudclinic.ai.langchain-sidecar.enabled=${LANGCHAIN_SIDECAR_ENABLED:false}` 及薄客户端 `LangChainSidecarClient`；开启时优先调用 LangGraph 侧车并将节点轨迹附加到 `metadata`，关闭或侧车不可达时无缝回退至现有 Spring AI 引擎。
- **Compose 接入**：在 `docker-compose.yml` 中作为独立可选服务接入（可配置 profile 或默认轻量运行）。
- **答辩亮点**：Java 微服务 + Python LangChain/LangGraph 异构双引擎 AI 编排架构。

### 2. Spring AI MCP（Model Context Protocol）Server
- **定位**：在 `backend-services/ai-service` 增量引入 Spring AI `1.1.8` 原生 MCP Server 能力（`spring-ai-starter-mcp-server-webmvc` 或兼容版本，需在计划阶段由 DSH 核实本机 Maven 仓库与 Spring AI 1.1.8 真实 artifact 名称及与现有 Security/Gateway 的兼容）。
- **轻量接入点**：新增 1 个独立的 MCP Tool 暴露配置类（如 `MedicalMcpToolRegistry`），把**已经实现**的 4 个只读医疗业务能力（`listDepartments`、`searchMedicines`、`checkDrugInteractions`、`resolveClinicalRule`）以标准 MCP Tools 暴露，不改动现有 `/api/ai/agent/**` 业务接口。
- **安全边界**：明确 MCP 端点鉴权/只读范围（绝不裸露无鉴权写库工具）。
- **答辩亮点**：基于最新 MCP（Model Context Protocol）标准协议开放 HIS 医疗业务工具。

### 3. Resilience4j 熔断与限流（高可用治理）
- **定位**：在 `backend-services/ai-service` 引入 `resilience4j-spring-boot3`（以及必要的 AOP 依赖，由计划阶段核实版本收敛与 Maven Enforcer 兼容）。
- **轻量接入点**：以注解式/声明式方式为 `DeepSeekSpringAiModelAdapter`（及 `LangChainSidecarClient`）加上 `@CircuitBreaker`、`@RateLimiter`（及 YAML 阈值配置），失败/熔断/限流时直接触发已有的 `DEGRADED` 确定性工具降级逻辑；同时暴露熔断器状态指标供 Actuator/Prometheus 采集。
- **答辩亮点**：大模型慢查询/故障时的熔断、限流、无感降级完整高可用闭环。

### 4. Apache ECharts 运营驾驶舱 + Prometheus & Grafana 可观测性监控
- **4A. Apache ECharts 前端运营驾驶舱**：
  - 在 `frontend/package.json` 引入 `echarts`；
  - 在管理员/运维端新增 1 个独立页面（如 `AiOpsDashboard.vue` 并挂入管理端菜单），使用 ECharts 渲染 4 张高颜值可视化图表：科室挂号分布、AI 导诊/处方/病历调用统计、DDI 风险等级拦截占比、Tool Calling 响应耗时与降级率（直接聚合现有后端接口或轻量统计接口，无数据时提供清晰空态/演示友好展示）。
- **4B. Prometheus + Grafana 监控体系**：
  - 在 `backend-services/pom.xml` 引入 `micrometer-registry-prometheus`，在核心服务放开 `/actuator/prometheus`（仅内网暴露，不经网关公网裸露）；
  - 新增 `monitoring/prometheus.yml` 与预置 Grafana Dashboard JSON（涵盖 QPS、P95/P99 延迟、JVM 内存、HikariCP 数据库连接池、Resilience4j 熔断状态与 AI 调用/降级指标）；
  - 在 `docker-compose.yml` 增加 `prometheus` 与 `grafana` 轻量服务（可设独立 profile 如 `monitoring` 或轻量随栈启动）。
- **答辩亮点**：前端企业级 AI 医疗运营大屏 + 云原生 Prometheus/Grafana 实时监控大屏（直接为 T10 性能测试报告提供高清图表截图）。

---

## 新会话启动指令（可直接复制使用）

> 请阅读 `docs/TECH_STACK_UPGRADE_PLAN.md`，按其中的轻量化、零侵入原则制定详细可落地的分阶段实施方案，调用 DSH（`dsh-baton`）进行只读审查并反复迭代直到计划收敛，然后等待我批准后再配合 DSH 执行。
