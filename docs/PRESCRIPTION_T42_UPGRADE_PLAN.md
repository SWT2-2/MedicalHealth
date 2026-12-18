# 处方助手（T4-2）全技术栈吸收升级实施方案（v3 — ✅ 已全部实施并真环境 24/24 E2E 验收通过）

> **实施与验收状态**：
> - Phase 1（Python 侧车 4 节点处方安全状态图 + 分句级临床否定词解析，`pytest` 45/45 PASS）：`4d80d80`
> - Phase 2（Java `ai-service` 独立 Resilience4j 实例 `langchainSidecarPrescription` + fail-closed 门禁全闭环，`ai-service` 118/118 PASS）：`3156a91`
> - Phase 3（前端 `PrescriptionAgentPanel.vue` 双引擎/4 节点轨迹/用药指导可视化 + 真全栈 24/24 E2E 全绿，真实 DeepSeek `deepseek-flash` `SPRING_AI+LANGGRAPH_SIDECAR` `lgMode=LLM` 0 降级）：已完成

> **目标**：将全项目所有高分技术栈与高级特性（**Python FastAPI + LangChain/LangGraph 4 节点状态图侧车、Spring AI 1.1.8 Tool Calling、Resilience4j 独立实例熔断限流、Spring AI MCP Server、Redis 7 缓存、Apache ECharts 可视化、Prometheus/Grafana 监控、患者用药指导与确定性临床规则引擎**）全部深度汇聚到 **处方助手（T4-2）**，使其在技术含金量、临床风控深度与答辩演示直观度上全面超越 AI 导诊及竞品项目。
>
> **硬约束**：
> 1. **零数据库迁移**：不新增任何 Flyway SQL 迁移，不改动现有表结构。
> 2. **零破坏性变更**：保留所有既有 `/api/ai/agent/prescription/**` 接口契约、既有 `@DataJpaTest` / 单元测试（`PrescriptionAgentServiceTest`、`LangChainSidecarClientTest` 的 5000ms 默认超时断言、`MedicalMcpServerEnabledTest` 的 4 工具断言）100% 兼容。
> 3. **开关可控与离线绿灯**：侧车调用受 `LANGCHAIN_SIDECAR_ENABLED`（默认 `false`）控制，关闭或不可达时无缝回退至现有 Spring AI 引擎；无外部容器时全仓 18 模块 `mvn test`、`pytest` 与 `npm run build` 保持 100% 绿灯。
> 4. **安全与风控底线**：侧车只读无状态、绝不接收或伪造 `patientId`；Java 端确定性 `DrugSafetyRuleService` 与侧车确定性筛查形成双保险——严禁降低 Java 端已检出的 `CRITICAL`/`UNKNOWN`/`HIGH` 风险等级（显式保持 fail-closed 严重度序：`CRITICAL > UNKNOWN > HIGH > MEDIUM > LOW`）。

---

## 一、 升级前后技术栈全景对比（T4-2 专属视角）

| 技术栈 / 高级能力 | 升级前 T4-2 现状 | 升级后 T4-2 完整形态 |
| :--- | :--- | :--- |
| **Spring AI 1.1.8 原生 Tool Calling + 两阶段确认** | ✅ 已有（`getVisitClinicalBundle` / `searchMedicines` / `checkDrugInteractions` + `ai-save-draft` / `ai-save-review` / `ai-confirm`） | ✅ 保持并增强：与 LangGraph 侧车构成 **Java + Python 异构双引擎**，且 confirm 阶段保留完整双引擎审计轨迹与风险底线门禁 |
| **Python FastAPI + LangChain / LangGraph 状态图** | ❌ 仅 T4-1 导诊独享 | ✅ **新增处方专属 4 节点 `StateGraph`**（`POST /v1/langchain/prescription-graph`：`collect_context → ddi_allergy_screen → dosage_llm_review → risk_gate`） |
| **Resilience4j 熔断 + 限流** | ⚠️ 仅覆盖 `deepseekAi` | ✅ **独立实例双层保护**：新增专属 `langchainSidecarPrescription` 熔断器与限流器（与导诊 `langchainSidecar` 故障隔离、Prometheus 指标独立区分） |
| **确定性医疗风控 + 用药指导** | ✅ Java `DrugSafetyRuleService`（DDI + 过敏） | ✅ **双引擎交叉校验**（Java 规则库 + Python 分句级临床否定词解析 + DDI/过敏/重复用药/超量筛查）+ **自动生成结构化患者用药指导（`counselingPoints`）** |
| **Spring AI MCP Server (`/mcp`)** | ✅ 已暴露 3 个处方相关工具（`searchMedicines`、`checkDrugInteractions`、`resolveClinicalRule`） | ✅ 保持 4 工具契约不变，在 T4-2 面板与文档中清晰关联 MCP 协议能力 |
| **Redis 7 缓存** | ✅ `catalog-service` 药品检索与详情已走 Redis 7 Cache-Aside | ✅ T4-2 药品检索链天然命中 Redis 7 缓存（零侵入） |
| **前端可视化与答辩直观度** | ⚠️ 仅展示纯文本风险提示与草案表格，且 confirm 后覆盖响应 | ✅ `PrescriptionAgentPanel.vue` 新增：**异构双引擎徽章**（读取 `langGraphMode`）、**4 节点 LangGraph 轨迹时间线**、**`langGraphAlerts` 告警渲染**、**患者用药指导卡片**，并在 confirm 后持久化保留展示 |
| **Prometheus / Grafana + ECharts 驾驶舱** | ✅ 已采集 `cloudclinic_ai_calls_total{scenario="PRESCRIPTION_ASSISTANT"}` 与处方风险分布图 | ✅ 新增 `resilience4j_circuitbreaker_calls_total{name="langchainSidecarPrescription"}` 专属处方侧车监控指标，大盘自动展示 |

---

## 二、 分阶段详细实施方案（共 3 个 Phase）

### Phase 1：Python 侧车新增处方 4 节点 LangGraph 状态图（`ai-langchain-sidecar/`）

1. **抽取共享基础模块（解决 L2 & H3）**：
   - 新增 `ai-langchain-sidecar/app/sidecar_llm.py`：提供 `build_deepseek_llm(timeout_seconds: float | None = None)`（读取 `DEEPSEEK_API_KEY`、`DEEPSEEK_MODEL`、`DEEPSEEK_BASE_URL`、`DEEPSEEK_THINKING_ENABLED`）；原有 `app/graph.py` 的 `_llm_client()` 保持函数名不变（内部可委托或保留，确保既有 11 条 `test_triage_graph.py` 对 `app.graph._llm_client` 的 monkeypatch 100% 兼容）。
   - 新增 `ai-langchain-sidecar/app/clinical_text.py`：**分句级临床过敏否定词解析器**（绝不复用 `graph.py` 仅回看 2 字符的 `_positive_hits`）：
     - 按中英文标点（`，,。;；、\n`）切分分句；
     - 同一分句内若包含不确定/双重否定短语（`不排除`、`未排除`、`不能排除`、`疑似`、`可能`、`待排`），按**临床保守原则一律判为阳性（触发告警）**；
     - 仅当分句内存在明确否定前缀（`无`、`否认`、`未见`、`未发现`、`没有`、`不过敏`）且**不含**上述不确定短语，且否定作用域覆盖该过敏关键词（如“无药物过敏史”、“无青霉素过敏”、“否认有青霉素过敏”、“否认过敏史”）时判为阴性；
     - 支持跨分句混写（如“无食物过敏，青霉素过敏”仍精确检出青霉素阳性）。
2. **新增严格 Pydantic v2 数据契约（`ai-langchain-sidecar/app/schemas.py`，解决 M5）**：
   - `PrescriptionDraftItemInput`（与 Java `PrescriptionItemRequest` 合法范围完全对齐）：
     - `drugName: str = Field(..., min_length=1, max_length=200)`（必填，主规则匹配键）
     - `genericName: str | None = Field(default=None, max_length=200)`
     - `medicineCode: str | None = Field(default=None, max_length=64)`
     - `dosage: str | None = Field(default=None, max_length=100)`
     - `frequency: str | None = Field(default=None, max_length=100)`
     - `durationDays: int | None = Field(default=None, ge=1, le=3650)`（更宽松覆盖 Java `ai-service` 的 `1..365` 及未设上限的模型草案）
     - `quantity: int | None = Field(default=None, ge=1, le=10000)`（对齐 Java 最大合法值 `10000`，确保 `HIGH_QUANTITY` 规则在 `31..10000` 全区间正常触发而非 422）
   - `PrescriptionGraphRequest`：所有可选字段均显式声明 `= None`：
     - `diagnosisSummary: str | None = Field(default=None, max_length=2000)`
     - `doctorIntent: str | None = Field(default=None, max_length=4000)`
     - `allergyHistory: str | None = Field(default=None, max_length=4000)`
     - `pastMedicalHistory: str | None = Field(default=None, max_length=4000)`
     - `items: list[PrescriptionDraftItemInput] = Field(default_factory=list, max_length=50)`
     - `traceId: str | None = Field(default=None, max_length=128)`
   - `PrescriptionGraphResponse`：`engine: Literal["langgraph"]`、`mode: EngineMode`、`riskLevel: Literal["LOW", "MEDIUM", "HIGH"]`、`riskFlags: list[str]`、`ddiAlerts: list[str]`、`allergyAlerts: list[str]`、`counselingPoints: list[str]`（至少 1 条、最多 5 条）、`summary: str`、`graphTrace: list[NodeTrace]`。
3. **新增 4 节点处方状态图（`ai-langchain-sidecar/app/prescription_graph.py`，解决 H1 / M4 / M5 / L1）**：
   - **状态合并契约（L1）**：沿用 `graph.py` 的无 reducer 模式，每个节点通过 `_append_trace(state, node, status, detail, started)` 返回累积后的完整 `graph_trace` 列表，保证最终恰好 4 个唯一节点且顺序严格固定：`("collect_context", "ddi_allergy_screen", "dosage_llm_review", "risk_gate")`。
   - **节点 1 `collect_context`**：清洗诊断、医生意图、过敏史、既往史与处方药品清单；当 `items` 为空时正常通过并记录 `items=0`（不报错）。
   - **节点 2 `ddi_allergy_screen`**：使用 `clinical_text.py` + 确定性规则集筛查（基于 `drugName` / `genericName` 匹配）：
     - 高危 DDI 对（如 `华法林 + 阿司匹林/布洛芬`、`氯吡格雷 + 奥美拉唑`、`克拉霉素 + 辛伐他汀`、`甲硝唑 + 头孢` 等）→ `DDI:*`（高危）+ `ddiAlerts`；
     - 过敏交叉反应（青霉素/阿莫西林/氨苄西林、头孢类、磺胺类、NSAIDs/阿司匹林/布洛芬）→ `ALLERGY:*`（高危）+ `allergyAlerts`；
     - 重复用药/超量检测（同通用名或同 `drugName` 重复、单品 `quantity > 30` 或 `durationDays > 90`）→ `DUPLICATE_THERAPY` / `HIGH_QUANTITY`（中危）。
   - **节点 3 `dosage_llm_review`（解决 H1 & M4）**：
     - **硬超时预算（H1）**：默认节点 LLM 超时 `PRESCRIPTION_LLM_TIMEOUT_SECONDS = 2.8` 秒（远小于 Java 端 5000ms HTTP 读超时），并在节点内通过 `concurrent.futures.ThreadPoolExecutor` + `future.result(timeout=budget)` 兜底强约束，确保即便上游网络卡顿或慢 LLM 也能在 ~3s 内于 Python 侧完成降级并返回 HTTP 200；
     - **区分未配置与调用异常（M4）**：
       - 当 `DEEPSEEK_API_KEY` 未配置时：`status="OK"`、`mode="DETERMINISTIC"`、`detail="llm=not_configured; mode=DETERMINISTIC"`；
       - 当已配置 Key 且 LLM 调用抛异常或超 2.8s 预算时：`status="DEGRADED"`、`mode="DETERMINISTIC"`、`detail="llmFallback=<ExcName>; mode=DETERMINISTIC"`。
   - **节点 4 `risk_gate`（解决 M5）**：
     - 命中 `ALLERGY:*` 或高危 `DDI:*` → 强制 `riskLevel="HIGH"`；命中中危/重复/超量 → 至少 `MEDIUM`；否则 `LOW`（大模型不可降级确定性风险）；
     - 无论 `items` 是否为空，均生成 ≥ 1 条结构化 `counselingPoints`（空草案时返回通用处方核对与过敏复核提示）与 `summary`。
4. **注册 FastAPI 路由（`ai-langchain-sidecar/app/main.py`）**：
   - 新增 `POST /v1/langchain/prescription-graph`（`response_model=PrescriptionGraphResponse`），记录结构化日志；`GET /health` 与 `POST /v1/langchain/triage-graph` 100% 不变。
5. **Python 单元测试（`ai-langchain-sidecar/tests/test_prescription_graph.py`）**：
   - 覆盖：正常低风险确定性模式（无 Key 时 `status="OK"` + `mode="DETERMINISTIC"` + `llm=not_configured`）；空 `items=[]` 仍返回 4 节点 + `LOW` + ≥1 条 `counselingPoints`；高危 DDI 拦截（华法林+阿司匹林 → `HIGH`）；过敏冲突 + **全部 6 种中文临床否定边界**（“不排除青霉素过敏”→阳性、“未排除青霉素过敏”→阳性、“无药物过敏史”→阴性、“否认有青霉素过敏”→阴性、“无青霉素过敏”→阴性、“无食物过敏，青霉素过敏”→阳性）；重复用药/超量（含 Java 最大合法值 `quantity=10000`）→ HTTP 200 + `HIGH_QUANTITY` + `MEDIUM`；**慢 LLM（stub sleep 4s）与异常 LLM** 均在 `< 3.5s` 返回 HTTP 200 且 `dosage_llm_review.status == "DEGRADED"`；FastAPI `TestClient` 路由契约测试。

---

### Phase 2：Java `ai-service` 独立实例薄客户端与 `PrescriptionAgentService` 全闭环接入

1. **独立 Resilience4j 实例配置（`backend-services/ai-service/src/main/resources/application.yml`，解决 M2）**：
   - 在 `resilience4j.circuitbreaker.instances` 新增 **`langchainSidecarPrescription`**（`slidingWindowSize: 10`, `minimumNumberOfCalls: 3`, `failureRateThreshold: 50`, `waitDurationInOpenState: 20s`, `ignoreExceptions: [RequestNotPermitted]`）；
   - 在 `resilience4j.ratelimiter.instances` 新增 **`langchainSidecarPrescription`**（`limitForPeriod: 20`, `limitRefreshPeriod: 1m`, `timeoutDuration: 500ms`）；
   - 与导诊 `langchainSidecar` 完全故障隔离，且 Prometheus 与 `AiOpsDashboard`（自动读取所有已注册 breaker/rateLimiter）能独立区分处方侧车与导诊侧车流量；
   - **同步核对 `AiOpsDashboardControllerTest`**：若既有测试写死了 breaker 数量（如 `== 2`），确认其只使用 mock registry 还是真实实例，确保零回归。
2. **新增 DTO 与精确字段映射（`backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/client/`，解决 M3）**：
   - `LangChainPrescriptionRequest.java`（含嵌套 `DraftItem(String drugName, String genericName, String medicineCode, String dosage, String frequency, Integer durationDays, Integer quantity)`，**不含 `patientId`**）：
     - 精确映射自 `PrescriptionAgentService.DraftLine`：`drugName = line.drugName()`、`genericName = null`、`medicineCode = null`、`dosage = line.dosage()`、`frequency = line.frequency()`、`durationDays = line.durationDays()`、`quantity = line.quantity()`；
     - `diagnosisSummary` 取自 `resolveDiagnosisSummary(modelResult, clinical)`（无模型结论时回退 `clinical.primaryDiagnosisName()`）；`allergyHistory` / `pastMedicalHistory` 严格取自服务端 `VisitClinicalContext`。
   - `LangChainPrescriptionResult.java`（标注 `@JsonIgnoreProperties(ignoreUnknown = true)`，映射全部 9 个响应字段并复用 `LangChainTriageResult.NodeTrace`）。
3. **扩展 `LangChainSidecarClient.java`（解决 M2）**：
   - 新增 `PRESCRIPTION_GRAPH_PATH = "/v1/langchain/prescription-graph"`；
   - 新增 `@CircuitBreaker(name = "langchainSidecarPrescription", fallbackMethod = "fallbackPrescriptionGraph")` + `@RateLimiter(name = "langchainSidecarPrescription")` 方法 `Optional<LangChainPrescriptionResult> prescriptionGraph(LangChainPrescriptionRequest request, String traceId)`；
   - 复用已强制 HTTP/1.1 的 `langchainSidecarRestClient`；`enabled=false` 或 `request == null` 直接返回 `Optional.empty()` 无网络 I/O；
   - **防御性入参裁剪（MEDIUM-1）**：序列化请求体时对字符串按上限安全截断（`drugName ≤ 200`、`diagnosisSummary ≤ 2000`、`doctorIntent/allergyHistory/pastMedicalHistory ≤ 4000`）、`items ≤ 50`、`quantity` 钳位至 `[1, 10000]`、`durationDays` 钳位至 `[1, 3650]`，彻底杜绝未校验的模型草案值触发 Python 422。
4. **`PrescriptionAgentService.java` 零侵入全闭环接入（解决 H2 / M1 / M6 / M7）**：
   - **单构造函数注入（M1）**：仿照 `TriageAgentService`，保留唯一的 13 参 `@Autowired` 构造函数接收 `ObjectProvider<LangChainSidecarClient>`（不保留传 `null` 的 12 参构造函数）；并在调用封装方法 `invokePrescriptionSidecar(...)` 内判断 `provider == null` 并加独立 `try { ... } catch (RuntimeException ex)` 保护，确保侧车任何异常绝不阻断处方辅助或确认。
   - **显式 fail-closed 严重度序合并（解决 M7 & HIGH-1）**：新增显式 `severityOrder(DrugRiskLevel)` 辅助方法，严格遵循领域 fail-closed 约定：**`CRITICAL=5, UNKNOWN=4, HIGH=3, MEDIUM=2, LOW=1`（`null=0`，仅表示缺失的可选侧车值）**；`elevateRisk(DrugRiskLevel base, DrugRiskLevel candidate)` 取严重度更高者，彻底保证 `Java CRITICAL + sidecar HIGH -> CRITICAL` 且 **`Java UNKNOWN + sidecar LOW -> UNKNOWN`**（绝不因侧车返回 `LOW` 而绕过 fail-closed 高危门禁）！
   - **assist 阶段（全量调用，空 `draftLines` 亦调用，解决 M5）**：
     - 在 `ensureDrugSafetyCheck` 之后调用 `invokePrescriptionSidecar(...)`；
     - 若返回非空：
       - `finalRiskLevel = riskLevelName(elevateRisk(parseRisk(finalRiskLevel), parseRisk(sidecar.riskLevel())))`；
       - 向 `structuredData` 写入：`orchestrationEngine = "SPRING_AI+LANGGRAPH_SIDECAR"`、`langGraphMode`、`langGraphRiskLevel`、`langGraphRiskFlags`、`langGraphTrace`、`langGraphSummary`、`counselingPoints`、`langGraphAlerts`（合并 `ddiAlerts` + `allergyAlerts`）；
       - **写入签名 payload（H2 & M6）**：在 `createPendingAction` 之前将上述侧车字段（含 `sidecarRiskLevel`、`langGraphTrace`、`counselingPoints`、`langGraphAlerts`、`orchestrationEngine`、`langGraphMode`）一并写入 `prescriptionPayload(...)`，由既有 SHA-256 验签保护。
   - **confirm 阶段完整闭环（解决 H2 & M6）**：
     - 在 `saveDraftAndConfirm(...)` 中：
       - 若 `!itemsChanged`：从签名 `payload` 读取 `sidecarRiskLevel` 作为**不可降级风险底线**，最终风险计算为 `elevateRisk(resolveRisk(...), parseRisk(sidecarRiskLevel))`——即便 `draftRound` 模型返回 `LOW`，也绝不可绕过 `CONFIRM_PRESCRIPTION_OVERRIDE` 门禁！
       - 若 `itemsChanged`：对医生调整后的最终 `finalLines` 重新调用 `invokePrescriptionSidecar(...)`（fail-open，不复用已过期的旧快照），用新侧车结果参与 `elevateRisk` 门禁计算与展示；
     - 在 `confirmedResult(...)` 与 `overrideRequiredResult(...)`（以及 `overridePayload(...)` / `confirmOverride(...)`）中回填保留 `sidecarRiskLevel`、`orchestrationEngine`、`langGraphMode`、`langGraphRiskLevel`、`langGraphRiskFlags`、`langGraphTrace`、`langGraphSummary`、`counselingPoints`、`langGraphAlerts`（`confirmOverride` 亦应用同一 `elevateRisk(..., parseRisk(sidecarRiskLevel))` 底线），确保前端在普通确认与人工复核确认两条路径后展示均不丢失！
5. **Java 单元测试**：
   - 扩展 `LangChainSidecarClientTest`：断言 `prescriptionGraph` 请求 JSON 契约（含 `quantity=10000` 最大合法值与超长/超界裁剪）、`@CircuitBreaker(name="langchainSidecarPrescription")` 与 `@RateLimiter(name="langchainSidecarPrescription")` 注解及独立 fallback、关闭时零网络 I/O、200 正常反序列化、500/超时降级；
   - 新增 `PrescriptionAgentSidecarTest`：覆盖①开启侧车返回 4 节点 `langGraphTrace` / `counselingPoints` / `orchestrationEngine`；②**Java `CRITICAL` + 侧车 `HIGH` → 仍为 `CRITICAL`**；③**Java `UNKNOWN` + 侧车 `LOW` → 仍为 `UNKNOWN` 且强制触发 `CONFIRM_PRESCRIPTION_OVERRIDE`**；④**`assist` 侧车 `HIGH` + `confirm` 模型 `LOW`（未改药）→ 强制拦截并签发 `CONFIRM_PRESCRIPTION_OVERRIDE`**；⑤医生改药时 `confirm` 重跑侧车；⑥普通 `confirm` 与 **`CONFIRM_PRESCRIPTION_OVERRIDE` 最终确认响应**均完整保留 `langGraphTrace` 与 `counselingPoints`；⑦侧车抛异常/provider 为 null 时 `assist` 正常成功。

---

### Phase 3：前端 `PrescriptionAgentPanel.vue` 可视化升级 + 真环境全链路验证

1. **前端类型与组件升级（`frontend/src/types.ts`、`frontend/src/components/ai/PrescriptionAgentPanel.vue`，解决 M6）**：
   - 在 `frontend/src/types.ts` 新增 `LangGraphNodeTrace` 接口（`node: string; status: string; detail: string; elapsedMs: number`）；
   - 在 `PrescriptionAgentPanel.vue` 中：
     - 标题栏双引擎徽章严格读取 `structured.orchestrationEngine` 与 `structured.langGraphMode`（不误读 `lastMode`）；
     - `safetyWarnings` 计算属性显式合并渲染 `structured.langGraphAlerts`（与既有 `interactionWarnings` / `drugSafetyFindings` 去重展示）；
     - 新增 **“LangGraph 4 节点处方安全编排轨迹”** 展示区（节点名、状态 Tag、耗时 `ms`、详情）；
     - 新增 **“患者用药指导（AI 临床宣教）”** 列表卡片（渲染 `structured.counselingPoints`）；
     - 因为后端 `confirm` 响应已回填全部侧车字段，确认保存处方后上述徽章、4 节点轨迹与用药指导均完整保留展示。
2. **全栈真环境验收与回归（解决 L3）**：
   - 扩展 `scripts/e2e-business-verify.mjs`：
     - 新增直连断言：`POST http://127.0.0.1:8120/v1/langchain/prescription-graph`（验证 4 节点顺序、`engine === "langgraph"`、高危 DDI 拦截 `riskLevel === "HIGH"`、`counselingPoints.length >= 1`）；
     - 扩展 `[D] Real DeepSeek T4-2 Prescription Agent`：断言 `mode === "SPRING_AI"`、`structuredData.orchestrationEngine === "SPRING_AI+LANGGRAPH_SIDECAR"`、`structuredData.langGraphTrace.length === 4`、`structuredData.counselingPoints.length >= 1`；
   - 显式启用完整演示栈重建重启并验证：
     ```bash
     LANGCHAIN_SIDECAR_ENABLED=true MCP_SERVER_ENABLED=true \
       docker compose --profile monitoring --profile sidecar up -d --build ai-langchain-sidecar ai-service frontend
     ```
   - 全量离线 + 在线回归：
     - `mvn -B -f backend-services/pom.xml test`（18/18 模块全绿）
     - 容器内 `pytest -q /app/tests`（导诊 + 处方全部通过）
     - `npm --prefix frontend ci && npm --prefix frontend run build`（前端构建全绿）
     - `PATH="$HOME/.local/bin:$PATH" node scripts/e2e-business-verify.mjs`（真全栈 + 真实 `deepseek-flash` 全绿）。

---

## 三、 协作分工（待用户批准后执行）

- **Phase 1（Python 侧车） & Phase 2（Java 客户端与服务接入 + 单测）**：由 Antigravity 落盘精简任务书 → 派发给 **DSH** 批量实现 → Antigravity 按模式 2 独立验收；
- **Phase 3（前端 `PrescriptionAgentPanel.vue` 可视化 + E2E 扩展 + 真全栈重建联调 + 文档同步与推送）**：按 `GEMINI.md` P1 前端视觉规则由 **Antigravity 直接完成**。
