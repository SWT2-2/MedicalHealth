# MedicalHealth 中医药 RAG 融合与处方助手（T4-2）落地实施方案（v3 · 最终收敛稿）

> **目标仓库**：`SWT2-2/MedicalHealth`（当前 `HEAD = f8a0ba4`）  
> **核心定位**：以 **T4-2 处方助手** 为核心（约 85%–90% 改动量），纵向贯通「药品目录 → 手动/模板/AI 三入口开方与审方 → 药房发药/养护 → 患者处方明细 → 管理端 RAG 治理与监控」全链路的中医药《中国药典》（2025 版一部）RAG 融合升级（附带门诊初步诊断的院内临床依据展开）。  
> **架构原则**：与现有 `Spring AI + ai-langchain-sidecar:8120` 双引擎完全正交、独立开关、独立降级、fail-closed 安全底线不回退、纯西药路径零污染、离线/测试环境零外部依赖阻塞。

---

## 一、源码级核查结论与全部工程修正（经 DSH 两轮只读审查验证）

原方案的业务闭环（先读病例再检索、药典条文约束院内选药、手动/模板/AI 三入口共用配伍规则 + 原文出处、多角色界面联动）**非常合理且命中现有代码真实痛点**。结合两轮源码级审查，本方案已解决以下 **10 项关键工程约束**：

1. **前置依赖显式化（`ai-rag-sidecar` 来源）**：当前仓库尚无 `ai-rag-sidecar/` 目录与 613 味药典语料（原稿来自 `yhhkiakai/yang`）。执行前由用户确认二选一：
   - **路径 A（首选）**：从 `yhhkiakai/yang` 同步/合入 `ai-rag-sidecar/`（含 613 味药材 / 7,408 小节语料与 23 项离线测试），在此基础上补齐精确分节查询与容器化集成；
   - **路径 B（自包含兜底）**：在当前仓库新建轻量 `ai-rag-sidecar/`（FastAPI + BM25 + 可选 BGE/RRF + 16 味入库饮片结构化药典语料），保持完全一致的 REST 契约，后续可无缝替换为完整 613 味语料。
2. **`PrescriptionAgentService.assist()` 提前读病例（无重复审计轨迹）**：
   - **审查发现（BLOCKER）**：`AuditingToolCallback` 每次 `call()` 无条件写入一条 `ToolCallTrace`，若提前调用带审计的 `ensureClinicalBundle`，正常路径与 `degradedPlan` 会再调一次 `getVisitClinicalBundle`，导致多出第 4 条轨迹并破坏 `PrescriptionAgentServiceTest:232-233, 308-309` 的 `containsExactly("getVisitClinicalBundle", "searchMedicines", "checkDrugInteractions")` 断言。
   - **修正方案**：
     1. 在 `assist()` 调用 RAG 前，**直接调用非审计的 `clinicalBundleLoader.load(scope.visitCaseId(), scope.actor(), scope.patientId(), effectiveTraceId)`** 预取病例并写入 `toolState.clinicalContext`；
     2. 改造 `PrescriptionAgentService.java:658-664` 的 `getVisitClinicalBundle` handler：检测到 `toolState.clinicalContext.get() != null` 时直接返回缓存的 `clinicalBundleView`（零重复下游 HTTP）；
     3. 保留工具列表与 `degradedPlan` 中的 `getVisitClinicalBundle`，让唯一一次审计轨迹由模型或降级计划发出，且现有 `ensureClinicalBundle`（817–826 行）在预取成功后自然 no-op。由此 **100% 保持 3 条有序 `toolCalls` 轨迹与 118 项单测全绿**。
3. **普通处方审方真实入口打通（避免死代码）**：
   - **审查发现（BLOCKER）**：普通处方审方实际链路为 `PrescriptionApplicationService:263-266` → `RestAiSceneClient:33-41` → `InternalAiController:32-38` → `AiApplicationService:225-229`；`AiPrescriptionReviewService` 全仓无调用点，仅改它会形成死代码与假绿测试。
   - **修正方案**：新增 `PrescriptionReviewEnricher` 协作组件并注入 `AiApplicationService.doInvoke()`，当 `request.scenario() == AiScenario.PRESCRIPTION_REVIEW` 时在持久化 `resultJson` 前统一执行确定性规则校验与药典证据合并（`AiPrescriptionReviewService` 复用同一链路）。
4. **普通处方审方 `allergyHistory` 数据源与 `InternalActorEnvelope` 透传**：
   - **审查发现（MAJOR）**：`AiOutpatientClient.ClinicalBundle` 不含 `allergyHistory`（过敏史来自 `AiPatientClient.PatientSummary` 或 `VisitClinicalBundleLoader`）；且当前 `RestAiSceneClient` / `InternalAiController` 未传递 `X-Actor-*` 头与 `X-Trace-Id`，无 actor 调用下游会触发 4xx。
   - **修正方案**：
     - 在 `prescription-service` 的 `PrescriptionApplicationService.createOrUpdateAiReview(currentUser, ...)` 构建真实 `InternalActorEnvelope`，经 `RestAiSceneClient` 通过 `X-Actor-*` 与 `X-Trace-Id` 请求头传至 `InternalAiController`；
     - `InternalAiController` 解析可选的 `InternalActorEnvelope` 与 `traceId` 传入 `AiApplicationService.invokeInternal(...)`；
     - `PrescriptionReviewEnricher` 使用 `AiPatientClient`（携带真实 `actor` 与 `traceId`，禁止 `actor=null` 或伪造角色）获取过敏史（空安全取值，下游异常时优雅降级为空不阻断审方），并通过 `TcmCatalogMappingRegistry` / 目录快照补全 `medicineCode` 后执行 `DrugSafetyRuleService.checkMedications(...)` + `RagSidecarClient.compatibilityEvidence(...)`，按 `CRITICAL > UNKNOWN > HIGH > MEDIUM > LOW` 取最高 `riskLevel` 合并进 `result` Map；
     - `prescription-service` 沿用已升级为 `LONGTEXT` 的 `prescription_ai_review_record.raw_result` 完整落盘（**零表结构变更**），绝不将药典原文塞入 `VARCHAR(2000)` 的 `medication_suggestions`/`interaction_warnings`。
5. **`DrugSafetyRuleService` 匹配键统一（`medicineCode` + `genericName`）**：
   - `V9_3_0__tcm_drug_safety_rules.sql` 同时填写 `medicine_code_a/b`（`MED-TCM-001` 等）与与 `medicine_catalog.generic_name` 完全一致的 `generic_name_a/b`；并在 `PrescriptionAgentService.checkMedications` 与 `PrescriptionReviewEnricher` 中通过 `TcmCatalogMappingRegistry` 补全真实 `medicineCode`，实现编码与通用名双匹配。
6. **门诊初步诊断临床依据展开（`DoctorRecord.vue` + `TEXT` 容量保护）**：
   - `AiApplicationService.doInvoke()` 在 `DIAGNOSTIC_ASSIST` 且 `rag.hit()` 为真时，向 `result` Map 写入 `ragEvidences`（最多 3 条：`[{chunkId, documentTitle, content}]`），**服务端对每条 `content` 做定长截断（≤ 600 字）**，确保不超过 `ai_suggestion_draft.content_json` 的 `TEXT`（64KB）上限；
   - `OutpatientApplicationService:384` 已整包保存 `response.result()`，无需改表；
   - 前端 `DoctorRecord.vue` 从已有计算属性 `latestAiResult.ragEvidences`（而非顶层 `latestAiContent`）读取并展开展示。
7. **双 Python 侧车正交分工与单一规则真相源**：
   - `ai-rag-sidecar:8121`：专注**只读知识检索**（《中国药典》BM25/BGE/RRF 混合检索、精确分节查询、配伍条文溯源、引用 ID 核验），独立 Resilience4j `ragSidecar` 熔断器与限流器，强制 `HttpClient.Version.HTTP_1_1`，紧超时 `connectTimeoutMs=1000` / `readTimeoutMs=2000`。
   - `ai-langchain-sidecar:8120`：专注**4 节点 LangGraph 安全图编排 + 剂量/过敏否定词/西药跨类审核 + 患者用药宣教**，保留现有 `langchainSidecarPrescription` 熔断器与 `2.8s` 节点硬超时。
   - 中药十八反确定性规则以 Java `ai_drug_safety_rule` + `DrugSafetyRuleService` 为唯一真相源，`ai-rag-sidecar:8121` 提供原文出处，`prescription_graph.py` 不重复硬编码同一套中药十八反告警，杜绝双份重复提示。
8. **纯西药零污染分流**：仅当医生意图命中中医/中药关键词、选用饮片模板或药单/候选药品含 `dosage_form='中药饮片'` / `MED-TCM-*` 时调用 `ai-rag-sidecar`；纯西药处方完全跳过。
9. **Flyway 版本、真实列定义与单测无冲突（已核实）**：
   - `catalog-service` `V1_7_0__tcm_catalog_and_templates.sql`（饮片 `id=1101..1116`, 模板 `id=3101..3102`，`WHERE NOT EXISTS` 幂等）；
   - `pharmacy-service` `V9_7_0__tcm_pharmacy_inventory.sql`（严格按 `pharmacy_inventory_item` 真实列，无 `safety_stock` 列，`drug_id=1101..1116`, `unit='袋'`, `locked_quantity=0`, `auto_dispense_enabled=true`, `status='ACTIVE'`）；
   - `ai-service` `V9_3_0__tcm_drug_safety_rules.sql`（`TCM-DDI-001` 川贝母+制附子 `CRITICAL`、`TCM-DDI-002` 法半夏+制附子 `CRITICAL`）；
   - 已核实 `catalog-service` / `pharmacy-service` 现有单测无表总行数硬编码断言。
10. **网关、鉴权与驾驶舱监控零侵入**：`/api/ai/rag/**` 复用现有 `/api/ai/**` 网关路由并在 Controller 校验角色；`AiOpsDashboardService` 动态遍历 `registry.getAllCircuitBreakers()` / `getAllRateLimiters()`，新增 `ragSidecar` 自动呈现且不破坏 `AiOpsDashboardControllerTest`。

---

## 二、分阶段实施计划与验收标准

### Phase 0：前置确认与 `ai-rag-sidecar` 服务就绪（Iter01 对齐）
- **交付**：确认 `ai-rag-sidecar` 来源（合入 `yhhkiakai/yang` 或仓库内构建同契约服务），提供 5 个 REST 接口：
  1. `GET /health` → `{status, retrievalMode, corpusVersion, herbCount, sectionCount, bgeLoaded}`
  2. `POST /v1/rag/search` → 混合检索（`query`, `sections`, `topK`, `herbFilter`）
  3. `POST /v1/rag/herb-sections` → 按规范药名 + 炮制规格 + 指定小节列表精确查询
  4. `POST /v1/rag/compatibility-evidence` → 按饮片规范名列表返回去重后的配伍禁忌原文出处
  5. `POST /v1/rag/verify-citations` → 校验 `citationId` 是否属于本次召回
- **映射配置**：维护 `tcm_catalog_mapping.json`（`drugId` + `MED-TCM-001..016` → 药典规范名、炮制规格、默认计价包装）。
- **验收**：`python3 -m pytest -v ai-rag-sidecar/tests` 全绿。

### Phase 1：基础数据层（3 份幂等 Flyway 迁移）
- `backend-services/catalog-service/src/main/resources/db/migration/V1_7_0__tcm_catalog_and_templates.sql`（16 味饮片 `1101..1116` + 2 套实训模板 `3101..3102`）
- `backend-services/pharmacy-service/src/main/resources/db/migration/V9_7_0__tcm_pharmacy_inventory.sql`（`drug_id=1101..1116` 初始库存）
- `backend-services/ai-service/src/main/resources/db/migration/V9_3_0__tcm_drug_safety_rules.sql`（`TCM-DDI-001` / `TCM-DDI-002`）
- **验收**：三服务单测与 Flyway 启动全绿。

### Phase 2：`ai-service` + `prescription-service` 后端核心接入
- **配置与客户端**：`RagSidecarProperties`（默认 `enabled=false`, `1000ms/2000ms`）、`RagSidecarClientConfig`（强制 `HTTP/1.1`）、`RagSidecarClient`（Resilience4j `ragSidecar` 熔断/限流）、`TcmCatalogMappingRegistry`。
- **`PrescriptionAgentService`**：非审计预取 `clinicalBundleLoader.load(...)` 写入 `toolState.clinicalContext` + handler 缓存短路；纯西药/中药分流；药典条文约束院内选药；`checkMedications` 补全 `medicineCode`；透传字符串 `externalCitations`、`itemReasons`、`compatibilityEvidences`（与数字 `chunkIds` 隔离）；保持 fail-closed 门禁与 3 条有序 `toolCalls` 轨迹。
- **普通处方统一审方**：`prescription-service` 透传 `InternalActorEnvelope` + `X-Trace-Id` → `InternalAiController` → `AiApplicationService.doInvoke()` 触发 `PrescriptionReviewEnricher`（`AiPatientClient` 查过敏史 + `DrugSafetyRuleService` + `RagSidecarClient.compatibilityEvidence`），结果合并进 `result` Map 并存入 `raw_result (LONGTEXT)`。
- **门诊诊断依据**：`AiApplicationService.doInvoke()` 在 `DIAGNOSTIC_ASSIST` 命中 RAG 时写入截断后（≤600 字/条，最多 3 条）的 `ragEvidences`。
- **只读接口与监控**：`GET /api/ai/rag/medicines/{medicineId}/monograph?role=DOCTOR|PHARMACIST`、`GET /api/ai/rag/status`、`AiOpsDashboardService` 暴露 `ragSidecarEnabled` / `ragSidecarStatus`。
- **验收**：新增 `RagSidecarClientTest`、`PrescriptionAgentRagTest`、`PrescriptionReviewEnricherTest`，执行 `mvn -B -f backend-services/pom.xml test`（18/18 模块全绿）。

### Phase 3：前端多角色界面接入（1 共用组件 + 8 现有页面）
- 新增共用组件：`frontend/src/components/common/HerbMonographDrawer.vue`（医生默认「注意」「用法与用量」，药师默认「贮藏」「性状」「鉴别」；检索模式/耗时折叠展示，不把排序分作为医疗可信度）。
- 8 个现有页面增量改造：`DoctorRecord.vue`（读 `latestAiResult.ragEvidences`）、`DoctorPrescription.vue`（饮片筛选/药典抽屉/配伍依据/改方重置「待复核」）、`PrescriptionAgentPanel.vue`（逐项推荐理由与「查看依据」+ 去重配伍依据，保留现有 LangGraph 4 节点轨迹与用药宣教）、`PharmacyWorkspace.vue`（饮片规格/注意事项/贮藏抽屉/单位统一）、`PatientPortal.vue`（饮片规格/数量单位/用法频次/金额）、`CatalogWorkspace.vue`（饮片筛选/药典关联标签/模板维护）、`AiWorkspace.vue`（只读药典知识源卡片）、`AiOpsDashboard.vue`（RAG 启用/健康/模式及 `ragSidecar` 熔断限流状态）。
- **验收**：`npm --prefix frontend run build`（`vue-tsc -b && vite build`）全绿。

### Phase 4：Docker Compose 编排与全栈 0-Mock 联调验收
- 更新 `docker-compose.yml`、`backend-services/docker-compose.yml`、`.env.example`（可选 `ai-rag-sidecar:8121`, `profiles: ["sidecar"]`, 默认 `RAG_SIDECAR_ENABLED=false`，支持 BM25 秒启与挂载 BGE 混合检索）。
- 扩展 `scripts/e2e-business-verify.mjs` 真实联调（中药意图先读病例再检索、川贝母+制附子在普通审方与 AI 处方助手均命中 `TCM-DDI-001` `CRITICAL` 并附药典条文、纯西药零污染、中药处方确认→缴费→发药→退库全链路、关闭侧车降级回归）。
