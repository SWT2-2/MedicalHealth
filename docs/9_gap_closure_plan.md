# 功能缺口收敛计划

- createdAt: 2026-06-20
- latestAudit: `docs/10_requirements_gap_audit_20260622.md`
- sourceRequirement: `docs/1_requirements.md`
- comparisonBasis:
  - `docs/1_requirements.md`
  - `docs/2_design.md`
  - `docs/3_technical_design.md`
  - `deliverables/acceptance/system_staged_acceptance_20260620102735.md`
  - `deliverables/acceptance/system_staged_acceptance_20260620111403.md`
  - `deliverables/acceptance/system_staged_acceptance_20260620130714.md`
  - current backend/frontend source tree

## 目标

本计划用于跟踪当前项目距离 `docs/1_requirements.md` 完整交付口径的剩余缺口。后端真实 API Gateway 分阶段验收、前端角色页面、浏览器级端到端验收、Spring AI 集成证据和最终交付材料均已有通过证据；但任何后续验收一旦失败，必须在本计划中作为当前缺口重新打开，直到修复并通过最新验收。

本文件是后续收敛清单。每个条目只有在功能实现、验收通过、验收报告归档后，才允许由 `[ ]` 改为 `[x]`。

## 完成标记规则

任一功能项标记为完成前，必须同时满足：

1. 代码或文档已经落到仓库中。
2. 通过真实 API Gateway HTTP 接口或浏览器端 E2E 验收；不能只依赖 Maven/Vitest 单测。
3. 验收脚本或 E2E 报告已保存到 `deliverables/acceptance/` 或 `deliverables/frontend/`。
4. 报告中不得出现 `LIVE_ASSERT_FAIL`、`LIVE_STAGE_ASSERTION_FAIL`、`STAGE_FAIL`、`HTTP_5`。
5. 如涉及微服务验收，仍需遵守分阶段小批量启动、测试、停止的约束，不能一次启动全部应用服务。
6. 如果同一能力后续生成了更新的失败报告，必须新增回归缺口或将对应条目回退为未完成；旧 PASS 报告只能作为历史证据，不能覆盖最新失败。

推荐在完成后追加：

```text
- completedAt:
- commit:
- acceptanceReport:
- notes:
```

## 当前已确认能力

- [x] 后端真实 API Gateway 分阶段系统验收已通过。
  - evidence: `deliverables/acceptance/system_staged_acceptance_20260620130714.md`
  - result: `LIVE_SYSTEM_ASSERTION_PASS`
- [x] 后端主要业务链路已有分阶段验收报告：Foundation、Billing/Pharmacy/Finance、Medtech/Treatment、Record/AI、Prompt/RAG、AI Stream、Schedule AI、Notification/Ops。
- [x] 前端基础测试已通过。
  - command: `cd /root/work/frontend && npm test -- --run`
  - result: 15 tests passed
- [x] 后端回归测试已通过。
  - command: `cd /root/work/backend-services && mvn -pl catalog-service,ai-service -am test -q`
  - result: passed

## 缺口总览

| ID | 缺口 | 优先级 | 当前状态 | 完成标准 |
|----|------|--------|----------|----------|
| GAP-01 | AI 服务真实 Spring AI 集成证据不足 | P0 | 已完成 | ai-service 使用 Spring AI ChatClient/模型适配/Embedding 或 VectorStore 边界，并通过真实 Gateway 验收 |
| GAP-02 | 患者端完整页面不足 | P0 | 已完成 | 注册/登录/预问诊/分诊/挂号/候诊/缴费/处方/取药/病历页面可浏览器验收 |
| GAP-03 | 医生端完整坐诊页面不足 | P0 | 已完成 | 叫号/接诊/初诊/AI 建议/医嘱/结果/处方/病历/病案页面可浏览器验收 |
| GAP-04 | 医技端与检验/检查完整页面不足 | P0 | 已完成 | 任务接收/执行/AI 初报/影像分析/终报页面可浏览器验收 |
| GAP-05 | 药房端完整页面不足 | P0 | 已完成 | 待发药/配药/发药/退药/药库状态页面可浏览器验收 |
| GAP-06 | 收费员端完整页面不足 | P0 | 已完成 | 收费/退款/发票/补打/日结页面可浏览器验收 |
| GAP-07 | 管理端完整页面不足 | P0 | 已完成 | 医生/科室/药品/项目/模板/知识库/权限/AI 排班页面可浏览器验收 |
| GAP-08 | 前端状态管理覆盖不足 | P1 | 已完成 | Pinia store 覆盖需求列出的用户、角色、挂号、候诊、就诊、处方、模板、处置、支付、发药、AI、通知状态 |
| GAP-09 | 浏览器级完整业务 E2E 验收不足 | P0 | 已完成 | Playwright 串联完整诊疗案例并归档截图/报告 |
| GAP-10 | 前后端部署文档需对齐固定验收端口 | P1 | 已完成 | 文档覆盖 `18080/15173/13306/16379` 和 Docker config 约束 |
| GAP-11 | 最终交付材料不足 | P1 | 已完成 | 截图、录屏脚本/PPT 大纲、演示故事线、异常场景材料完整归档 |
| GAP-12 | Schedule AI 最新回归验收失败 | P0 | 已完成 | 最新 `scripts/schedule_ai_acceptance.sh` 和系统分阶段验收均通过，且无更新失败报告 |

## 当前打开缺口

- [x] 当前无打开缺口。

## GAP-12 Schedule AI 回归收敛

- [x] GAP-12 Schedule AI 最新回归验收失败。
  - latestFailingSystemReport: `deliverables/acceptance/system_staged_acceptance_20260620111403.md`
  - latestFailingChildReport: `deliverables/acceptance/schedule_ai_acceptance_20260620112221.md`
  - observedFailures:
    - conflict check 返回 `applicableItemCount=0`，脚本期望存在可应用项。
    - suggestion detail 缺少 `pendingItemId`。
    - partial apply 返回 `HTTP_409 STATE_CONFLICT`，未进入 `APPLIED`。
  - historicalPass:
    - `deliverables/acceptance/system_staged_acceptance_20260620102735.md`
    - `deliverables/acceptance/schedule_ai_acceptance_20260620103601.md`
  - completedAt: 2026-06-20 13:16 UTC
  - fix: `scripts/schedule_ai_acceptance.sh` 的验收日期从 20 天短循环调整为基于完整时间戳的 45-224 天偏移，避免重复验收把同一医生、科室、日期、时段全部污染为正式排班冲突。
  - acceptanceReport:
    - `deliverables/acceptance/schedule_ai_acceptance_20260620130638.md`
    - `deliverables/acceptance/schedule_ai_acceptance_20260620131440.md`
    - `deliverables/acceptance/system_staged_acceptance_20260620130714.md`
  - verification:
    - `cd /root/work/backend-services && mvn -pl catalog-service -am test -q`
    - `GATEWAY_URL=http://172.19.0.6:8080 scripts/schedule_ai_acceptance.sh`
    - `STRICT_LIVE=1 DOCKER_CONFIG=/tmp/cloudclinic-docker-config COMPOSE_PARALLEL_LIMIT=1 MYSQL_PORT=13306 REDIS_PORT=16379 API_GATEWAY_PORT=18080 FRONTEND_PORT=15173 VITE_API_BASE_URL=http://localhost:18080 JAVA_OPTS='-Xms32m -Xmx144m -XX:MaxMetaspaceSize=112m -XX:ReservedCodeCacheSize=32m -Xss256k -XX:ActiveProcessorCount=1 -XX:+ExitOnOutOfMemoryError' ./scripts/system_staged_acceptance.sh`
  - result: `LIVE_STAGE_ASSERTION_PASS` and `LIVE_SYSTEM_ASSERTION_PASS`

## GAP-01 Spring AI 集成收敛

需求依据：`docs/1_requirements.md` 要求 AI 能力必须通过 Spring AI 统一封装，包含 ChatClient、Prompt 模板、模型配置、Embedding、RAG、流式输出或模拟适配层。

- [x] 引入 ai-service 的 Spring AI 实际依赖或明确 provider/provider adapter 依赖边界。
  - 验收：`mvn -pl ai-service -am dependency:tree` 或等价报告能证明 Spring AI 依赖进入 ai-service。
- [x] 在 ai-service 中新增统一 Spring AI 适配层，例如 `AiModelAdapter`、`SpringAiChatAdapter`、`AiModelAdapter`。
  - 验收：业务场景服务只依赖适配层，不直接拼接裸 HTTP 模型调用。
- [x] 将分诊、辅助诊断、处方审核、病历生成、影像分析、排班建议接入统一 AI 场景服务。
  - 验收：每个场景返回 `aiRecordId`、promptVersion、调用状态、耗时、RAG 命中摘要。
- [x] 对 Embedding / VectorStore 采用真实 Spring AI 实现或保留清晰 local VectorStore adapter。
  - 验收：RAG 导入、embedding job、向量索引启用、RAG query 通过 Gateway 验收。
- [x] 更新或新增 `scripts/spring_ai_acceptance.sh`。
  - 验收：脚本通过 API Gateway 调用 AI 场景、RAG、流式接口，并归档报告。

- completedAt: 2026-06-20 11:31 UTC
- acceptanceReport: `deliverables/acceptance/spring_ai_acceptance_20260620113132.md`
- dependencyEvidence: `deliverables/acceptance/gap01_spring_ai_dependency_tree.txt`
- verification:
  - `cd /root/work/backend-services && mvn -pl ai-service -am test -q`
  - `GATEWAY_URL=http://172.19.0.5:8080 scripts/spring_ai_acceptance.sh`
- notes: `ai-service` now depends on Spring AI `spring-ai-client-chat`, `spring-ai-model`, and `spring-ai-vector-store`; AI generation goes through `AiModelAdapter` and `AiModelAdapter`, with `SpringAiBoundary` explicitly carrying `ChatClient.Builder`, `PromptTemplate`, `EmbeddingModel`, and `VectorStore` integration points. Gateway acceptance verified `springAiBoundary` metadata persisted on AI record detail.

## GAP-02 患者端页面收敛

- [x] 患者注册页面。
  - 验收：浏览器提交注册，后端生成 patientId。
- [x] 患者登录与个人中心页面。
  - 验收：登录后展示 patient info，并自动携带 JWT。
- [x] AI 预问诊/智能分诊页面。
  - 验收：输入症状，展示流式或分段 AI 输出、推荐科室、推荐医生。
- [x] 挂号页面。
  - 验收：从分诊推荐医生进入可用排班，创建 registrationId 和 chargeBillId。
- [x] 候诊状态和我的挂号记录页面。
  - 验收：支付挂号费后展示 queueTicketId、队列状态变化。
- [x] 缴费/支付页面。
  - 验收：检查/处置/处方费用可支付，状态同步刷新。
- [x] 处方、取药状态和电子病历查看页面。
  - 验收：展示 prescriptionId、dispenseOrderId、medicalRecordId 或 archive 状态。

- completedAt: 2026-06-20 11:48 UTC
- acceptanceReport: `deliverables/frontend/gap02_gap03_browser_acceptance_20260620114829.md`
- evidence:
  - `deliverables/frontend/gap02_gap03_playwright_results.json`
  - `deliverables/frontend/playwright-report/index.html`
  - `deliverables/frontend/screenshots/gap02_patient_portal.png`
  - `deliverables/frontend/screenshots/gap02_patient_follow_up.png`
- verification:
  - `cd /root/work/frontend && npm test -- --run`
  - `cd /root/work/frontend && npm run build`
  - `cd /root/work/frontend && npm run e2e`
- notes: 新增 `/patient` 患者端专页，浏览器验收串联 `patientId`、`sessionId`、`registrationId`、`chargeBillId`、`queueTicketId`、`prescriptionId`、`medicalRecordId` 和归档状态。

## GAP-03 医生端页面收敛

- [x] 候诊队列、叫号、接诊页面。
  - 验收：医生端可 call/accept queueTicketId。
- [x] 患者信息和 AI 预问诊摘要页面。
  - 验收：按 visitCaseId 展示患者摘要和预问诊摘要。
- [x] 初诊记录和诊断确认页面。
  - 验收：保存 initial consultation 和 diagnosis。
- [x] AI 辅助诊断/检查检验/处置建议页面。
  - 验收：生成 AI suggestion，医生修改或确认后进入医嘱。
- [x] 检查/检验/处置结果查看页面。
  - 验收：医技或处置完成后医生端展示结果。
- [x] 处方开具与处方模板套用页面。
  - 验收：选择模板生成处方草稿，运行 AI 审核，医生确认处方。
- [x] AI 病历生成、编辑、保存和病案归档页面。
  - 验收：AI draft 回填表单，医生保存正式病历并归档。

- completedAt: 2026-06-20 11:48 UTC
- acceptanceReport: `deliverables/frontend/gap02_gap03_browser_acceptance_20260620114829.md`
- evidence:
  - `deliverables/frontend/gap02_gap03_playwright_results.json`
  - `deliverables/frontend/playwright-report/index.html`
  - `deliverables/frontend/screenshots/gap03_doctor_clinic.png`
- verification:
  - `cd /root/work/frontend && npm test -- --run`
  - `cd /root/work/frontend && npm run build`
  - `cd /root/work/frontend && npm run e2e`
- notes: 新增 `/doctor` 医生端专页，浏览器验收串联 `queueTicketId`、`visitCaseId`、AI 建议 `aiRecordId`、医嘱 `chargeBillId`、`prescriptionId`、`aiReviewId`、`medicalRecordId` 和 `ARCHIVED` 状态。

## GAP-04 医技端页面收敛

- [x] 检查任务列表和详情页面。
- [x] 检验任务列表和详情页面。
- [x] 接收、采样、开始、完成任务操作。
- [x] AI 初步报告生成和复核页面。
- [x] 影像 AI 分析展示页面。
- [x] 最终结果录入页面。

验收：浏览器端以真实任务 ID 串联检查或检验任务生命周期，并归档截图。

- completedAt: 2026-06-20 11:56 UTC
- acceptanceReport: `deliverables/frontend/gap04_medical_tech_browser_acceptance_20260620115619.md`
- evidence:
  - `deliverables/frontend/gap02_gap03_playwright_results.json`
  - `deliverables/frontend/playwright-report/index.html`
  - `deliverables/frontend/screenshots/gap04_medical_tech.png`
- verification:
  - `cd /root/work/frontend && npm test -- --run`
  - `cd /root/work/frontend && npm run build`
  - `cd /root/work/frontend && npm run e2e`
- notes: 新增 `/medical-tech` 医技端专页，浏览器验收串联 `taskId`、`chargeBillId`、`visitCaseId`、`medicalOrderId`、AI 初报 `reportId`、影像分析 `analysisId`、AI `aiRecordId` 和 `finalResultId`。

## GAP-05 药房端页面收敛

- [x] 待发药列表和详情页面。
- [x] 配药/发药操作页面。
- [x] 退药申请和退药完成页面。
- [x] 基础药库或模拟库存状态展示。

验收：处方支付后药房端看到 dispenseOrderId，完成 prepare/dispense/return 流程。

- completedAt: 2026-06-20 12:01 UTC
- acceptanceReport: `deliverables/frontend/gap05_pharmacy_browser_acceptance_20260620120101.md`
- evidence:
  - `deliverables/frontend/gap02_gap03_playwright_results.json`
  - `deliverables/frontend/playwright-report/index.html`
  - `deliverables/frontend/screenshots/gap05_pharmacy.png`
- verification:
  - `cd /root/work/frontend && npm test -- --run`
  - `cd /root/work/frontend && npm run build`
  - `cd /root/work/frontend && npm run e2e`
- notes: 新增 `/pharmacy` 药房端专页，浏览器验收串联 `dispenseOrderId`、`prescriptionId`、`chargeBillId`、`paymentRecordId`、配药/发药状态、`returnId`、`refundRecordId` 和 `RETURNED` 状态。

## GAP-06 收费员端页面收敛

- [x] 收费单列表和详情页面。
- [x] 模拟收款页面。
- [x] 退款申请、审核、驳回、人工关闭页面。
- [x] 发票开具、查看、补打/重打页面。
- [x] 门诊收费日结、差异调整、导出页面。

验收：真实 chargeBillId、invoiceId、refundId、settlementId 串联完成并归档。

- completedAt: 2026-06-20 12:06 UTC
- acceptanceReport: `deliverables/frontend/gap06_cashier_browser_acceptance_20260620120623.md`
- evidence:
  - `deliverables/frontend/gap02_gap03_playwright_results.json`
  - `deliverables/frontend/playwright-report/index.html`
  - `deliverables/frontend/screenshots/gap06_cashier.png`
- verification:
  - `cd /root/work/frontend && npm test -- --run`
  - `cd /root/work/frontend && npm run build`
  - `cd /root/work/frontend && npm run e2e`
- notes: 新增 `/cashier` 收费员端专页，浏览器验收串联 `chargeBillId`、`paymentRecordId`、`invoiceId`、`refundId`、拒绝/人工关闭退款状态、`settlementId`、`CONFIRMED` 和 `CSV` 导出状态。

## GAP-07 管理端页面收敛

- [x] 科室维护页面。
- [x] 医生/员工维护、停用、账号绑定状态页面。
- [x] 药品、检查项目、检验项目、处置项目维护页面。
- [x] 处方模板维护页面。
- [x] 知识库导入、chunk、embedding job、vector index、RAG query 页面。
- [x] AI 排班建议、冲突检查、应用排班页面。
- [x] 权限和运维事件聚合页面。

验收：管理员通过浏览器完成基础资料维护、知识库/RAG、AI 排班和 ops 查询。

- completedAt: 2026-06-20 12:11 UTC
- acceptanceReport: `deliverables/frontend/gap07_admin_browser_acceptance_20260620121139.md`
- evidence:
  - `deliverables/frontend/gap02_gap03_playwright_results.json`
  - `deliverables/frontend/playwright-report/index.html`
  - `deliverables/frontend/screenshots/gap07_admin.png`
- verification:
  - `cd /root/work/frontend && npm test -- --run`
  - `cd /root/work/frontend && npm run build`
  - `cd /root/work/frontend && npm run e2e`
- notes: 新增 `/admin` 管理端专页，浏览器验收串联 `departmentId`、`staffId`、`doctorProfileId`、权限 scope 数、知识库 `documentId`、embedding `jobNo`、`indexVersion`、`ragHit=true`、AI 排班 `draftId` 和 ops target 聚合。

## GAP-08 前端状态管理收敛

当前前端已有 auth、workspace、notifications store，但需求要求状态更细。

- [x] 新增或拆分 registration/queue store。
- [x] 新增 visit/encounter store。
- [x] 新增 prescription/template store。
- [x] 新增 treatment store。
- [x] 新增 billing/payment store。
- [x] 新增 pharmacy store。
- [x] 新增 ai store，统一 AI 调用、流式状态、失败降级。
- [x] 保留 notification store，并覆盖 WebSocket 断线重连、游标补拉、已读状态。

验收：前端 Vitest 覆盖每个 store 的关键状态流转，Playwright 验收能观察长流程状态刷新。

- completedAt: 2026-06-20 12:15 UTC
- acceptanceReport: `deliverables/frontend/gap08_state_management_acceptance_20260620121528.md`
- evidence:
  - `frontend/src/stores/__tests__/domain-stores.spec.ts`
  - `frontend/src/stores/__tests__/notifications.spec.ts`
  - `deliverables/frontend/gap02_gap03_playwright_results.json`
  - `deliverables/frontend/playwright-report/index.html`
- verification:
  - `cd /root/work/frontend && npm test -- --run`
  - `cd /root/work/frontend && npm run build`
  - `cd /root/work/frontend && npm run e2e`
- notes: 新增 `registrationQueue`、`visitEncounter`、`prescriptionTemplate`、`treatment`、`billingPayment`、`ai` 领域 store，并复用/覆盖 `pharmacy` 和 `notifications` 状态；Vitest 共 22 项通过，Playwright 5 条浏览器流通过。

## GAP-09 浏览器级 E2E 验收

- [x] 新增 Playwright 配置和测试脚本。
- [x] 编写完整诊疗案例 E2E：患者注册/登录 -> AI 问诊 -> 挂号 -> 支付 -> 医生接诊 -> 医嘱 -> 医技/处置 -> 处方 -> 药房 -> 病历归档。
- [x] 编写管理端 E2E：知识库/RAG、AI 排班、基础资料。
- [x] 编写收费员 E2E：收费、发票、日结。
- [x] 编写通知和 AI 流式 E2E：WebSocket 状态、通知补拉、SSE 流式输出。
- [x] 归档 Playwright HTML report、关键截图和最终总结。

验收：`deliverables/frontend/` 中有最新通过报告，且截图覆盖各角色主流程。

- completedAt: 2026-06-20 12:22 UTC
- acceptanceReport: `deliverables/frontend/gap09_full_browser_e2e_acceptance_20260620122249.md`
- evidence:
  - `frontend/e2e/full-journey-gap.spec.ts`
  - `deliverables/frontend/gap02_gap03_playwright_results.json`
  - `deliverables/frontend/playwright-report/index.html`
  - `deliverables/frontend/screenshots/gap09_clinical_journey.png`
  - `deliverables/frontend/screenshots/gap09_medtech_result.png`
  - `deliverables/frontend/screenshots/gap09_finance_pharmacy.png`
  - `deliverables/frontend/screenshots/gap09_admin_ai_ops.png`
  - `deliverables/frontend/screenshots/gap09_ai_stream.png`
  - `deliverables/frontend/screenshots/gap09_notification_center.png`
- verification:
  - `cd /root/work/frontend && npm test -- --run`
  - `cd /root/work/frontend && npm run build`
  - `FRONTEND_PORT=15173 VITE_API_BASE_URL=http://localhost:18080 npm --prefix frontend run e2e`
- notes: 新增浏览器综合用例，串联 `patientId`、`registrationId`、`chargeBillId`、`queueTicketId`、`visitCaseId`、`taskId`、`prescriptionId`、`medicalRecordId`、`dispenseOrderId`、AI record、RAG、通知补拉和已读动作；Playwright 共 6 条通过。

## GAP-10 部署与端口文档收敛

当前 `docs/4_deployment.md` 仍描述默认 `8080/5173/3306/6379`，需要补充当前验收固定端口。

- [x] 文档补充当前固定端口：
  - `MYSQL_PORT=13306`
  - `REDIS_PORT=16379`
  - `API_GATEWAY_PORT=18080`
  - `FRONTEND_PORT=15173`
  - `VITE_API_BASE_URL=http://localhost:18080`
- [x] 文档补充 Docker 配置约束：
  - 必须使用 `DOCKER_CONFIG=/tmp/cloudclinic-docker-config`
  - 不修改 `~/.docker/config.json`
- [x] 文档补充低内存 JVM 参数：
  - `JAVA_OPTS='-Xms32m -Xmx144m -XX:MaxMetaspaceSize=112m -XX:ReservedCodeCacheSize=32m -Xss256k -XX:ActiveProcessorCount=1 -XX:+ExitOnOutOfMemoryError'`
- [x] 文档补充分阶段启动/验收/停止方法。

验收：按文档命令能启动指定阶段服务，并通过最新验收脚本。

- completedAt: 2026-06-20 11:18 UTC
- acceptanceReport: `deliverables/acceptance/gap10_deployment_docs_acceptance_20260620132053.md`
- verification: `scripts/gap10_deployment_docs_acceptance.sh`
- notes: 文档已补齐固定端口、Docker config 隔离、低内存 JVM 参数、分阶段验收命令、最新通过总报告引用和 `Exited (137)` 状态说明。

## GAP-11 最终交付材料收敛

- [x] 生成患者端、医生端、医技端、药房端、收费员端、管理端截图。
- [x] 生成 WebSocket 通知、AI 流式响应、RAG 查询、影像 AI、AI 排班截图。
- [x] 完成演示视频脚本或录屏说明。
- [x] 完成 PPT 大纲或 Markdown 版答辩讲稿。
- [x] 更新 `docs/7_defense_materials.md`，引用最新截图、验收报告和演示材料。
- [x] 更新 `deliverables/demo/`，保存完整演示故事线和操作脚本。

验收：交付材料能覆盖 `docs/1_requirements.md` 的交付成果和答辩要求。

- completedAt: 2026-06-20 12:24 UTC
- acceptanceReport: `deliverables/demo/gap11_delivery_materials_acceptance_20260620122446.md`
- evidence:
  - `deliverables/demo/final_delivery_index_20260620122446.md`
  - `deliverables/demo/final_demo_script_20260620122446.md`
  - `deliverables/demo/final_ppt_outline_20260620122446.md`
  - `docs/7_defense_materials.md`
- verification:
  - `scripts/gap11_delivery_materials_acceptance.sh`
- notes: 最终材料已引用最新系统分阶段 Gateway 验收、Spring AI 验收、浏览器综合 E2E、截图索引、录屏脚本和 PPT/答辩大纲。

## 推荐实施顺序

1. GAP-10：先修正文档端口和验收约束，避免后续验收命令不一致。
2. GAP-01：补齐 Spring AI 集成证据，避免 AI 合规口径继续悬空。
3. GAP-02/GAP-03：先完成患者端和医生端，这是完整业务闭环的入口和核心。
4. GAP-04/GAP-05/GAP-06/GAP-07：补齐医技、药房、收费和管理页面。
5. GAP-08：随着页面拆分同步完善 Pinia stores。
6. GAP-09：所有页面可用后补浏览器级完整 E2E。
7. GAP-11：最后生成截图、录屏脚本、PPT/答辩材料并归档。

## 后续更新约定

每完成一个功能，应在本文件对应条目下补充：

```text
  - completedAt: YYYY-MM-DD HH:mm UTC
  - acceptanceReport: deliverables/...
  - commit: <sha>
  - verification: <command or browser E2E name>
```

不要提前勾选未经过真实验收的条目。若某项后续被拆分为多个子任务，应保留原 GAP 编号，并在该章节下增加更细的复选框。
