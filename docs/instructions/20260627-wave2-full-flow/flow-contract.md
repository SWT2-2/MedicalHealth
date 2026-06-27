# Wave2 全流程业务契约

## 元信息

- 创建时间：2026-06-27 13:55
- 创建者：Codex Wave2 子 Agent：全流程业务契约
- 当前 worktree：`/mnt/e/Dev/Projects/MedicalHealth/SWT2-2-MedicalHealth-wave2-flow-contract`
- 当前分支：`meilingluo/wave2-flow-contract`
- 目标集成分支：`meilingluo-fix`
- 禁止触碰分支：`main`
- 关联 prompt：`docs/instructions/20260627-wave2-full-flow-prompts/01-flow-contract.md`

## 契约目标

“全流程打通”不是页面能点完，而是同一个患者、同一次挂号、同一个 `visitCaseId` 从患者端进入，经过挂号收费、队列接诊、医生诊疗、医嘱收费、执行结果、处方收费、药房发药、正式病历和病案归档后，患者端能读取归档后电子病历和通知。所有成功提示必须来自后端命令返回、刷新后的读模型、Outbox/Inbox 事件结果或可查询的业务事实。

主链路 smoke 不允许在中途用本地状态或静态样例替代后端事实。fixture 只能用于账号、基础目录、排班、药品、检查/检验/处置项目、AI/RAG 可用性和可逆的初始测试数据；如果从中间步骤 fixture 进入，只能作为模块级验证，不能宣称全流程打通。

## 主链路验收表

| # | 步骤 | 操作角色 | 页面入口 | API / 后端服务 | 前置状态 | 生成的后端事实 | 下游可观察状态 | 验收证据 | 可接受的 fixture 入口 | 不能接受的假成功方式 |
|---|---|---|---|---|---|---|---|---|---|---|
| 1 | 患者注册/登录 | 患者 | 登录页 / 患者端入口 | `POST /api/patient/register`、`POST /api/patient/login`、`GET /api/patient/info`；`patient-service`、`auth-service` | 可使用未注册手机号或已存在测试患者；captcha 按当前登录契约提供 | `patient` 档案、患者账号、access token、患者身份快照 | 患者端显示真实患者资料；后续请求携带患者 token | 注册返回 `patientId`；登录返回 token；`/api/patient/info` 返回同一患者 | 可 fixture 预置患者账号；仍必须真实登录并读取资料 | 前端写死患者姓名、跳过登录、只保存本地 token、失败后仍进入流程 |
| 2 | AI 预问诊/分诊 | 患者 | 患者端预问诊 / 挂号前问诊入口 | `POST /api/triage/consult`，或 `POST /api/patient/pre-consultations`、`/{sessionId}/messages`、`/{sessionId}/triage`；`patient-service`、`ai-service` | 已登录患者；症状文本和基础资料可用 | `pre_consultation_session`、`pre_consultation_message`、`triage_result`；状态达到 `TRIAGE_COMPLETED` 或明确降级终态 | 挂号页面可读取推荐科室/医生；挂号请求可携带 `preConsultationSessionId` / `triageResultId` | 返回 `sessionId`、`triageResultId`、推荐科室/医生；数据库或 API 可查会话绑定前状态 | 可 fixture 症状文本、AI 降级开关或 RAG 种子；不能 fixture 结果对象替代接口 | 页面直接根据关键词本地生成推荐；AI 流式片段未落库却显示完成；降级结果未标明 |
| 3 | 排班推荐 | 患者 / 收费员 / 管理员预置 | 患者挂号页、窗口挂号页、管理员排班页 | `GET /api/catalog/schedules/available`；可选 `POST /api/catalog/schedule-suggestions`、`/{id}/conflicts/check`、`/{id}/apply`；`catalog-service` | 存在启用科室、医生、号源和排班；可用步骤 2 推荐科室过滤 | 选中的 `scheduleId`、排班快照、剩余号源预检查结果 | 挂号页显示可挂号医生和剩余号源；推荐医生被标记但仍来自 catalog | API 返回 `scheduleId`、`doctorProfileId`、`departmentId`、`remainingQuota`、`registrationFee` | 可 fixture 基础科室、医生和排班；AI 排班草案可作为独立验证 | 页面静态排班列表；忽略 `remainingQuota`；推荐结果绕过 catalog 正式排班 |
| 4 | 挂号 | 患者 / 收费员 | 患者挂号页 / 窗口挂号 | `POST /api/registrations`；`registration-service` 同步调用 `billing-service` 建挂号收费单，并调用 patient internal 绑定预问诊 | 已选 `scheduleId`；步骤 2 会话可绑定；患者身份明确 | `registration`、`registrationNo`、`chargeBillId`、排班号源占用、预问诊绑定到挂号 | 患者/收费员可刷新 `GET /api/registrations` 看到挂号单；收费单可查 | 返回同一 `registrationId`、`registrationNo`、`chargeBillId`；`preConsultationSessionId` 绑定成功 | 可 fixture 已登录患者和排班；不能 fixture 挂号单本身用于主链路 | 前端生成挂号号；无 `chargeBillId` 却允许缴费；未携带/绑定预问诊仍声称闭环 |
| 5 | 挂号缴费 | 患者 / 收费员 | 患者缴费入口 / 收费员工作台 | `POST /api/billing/charge-bills/{id}/pay`；`billing-service` 发布 `PaymentSucceededEvent(REGISTRATION)`；`registration-service` 消费后创建候诊票；`outpatient-service` 消费 `RegistrationPaidEvent` 创建 `VisitCase` | 步骤 4 挂号收费单未支付 | `payment_record`、挂号 `PAID`、`queueTicketId`、`RegistrationPaidEvent`、`VisitCase` | 患者挂号列表显示 `queueTicketId`；医生队列出现候诊票；门诊可按 `registrationId` 查 `VisitCase` | 支付返回 `paymentRecordId/paymentNo/status`；刷新 `registration` 有 `queueTicketId`；`GET /api/outpatient/visit-cases/by-registration` 返回 `visitCaseId` | 模块验证可 fixture 已支付挂号单；全流程必须真实支付触发队列和 `VisitCase` | 点击后只改前端状态；未刷新后端仍显示已缴费；无队列/就诊病例也算成功 |
| 6 | 候诊/叫号/接诊 | 医生 / 护士角色 / 患者只读观察 | 医生患者队列；患者候诊页 | `GET /api/registrations/queue`、`POST /api/registrations/queue/call-next`、`POST /api/registrations/queue/{ticketId}/accept`；`registration-service` | 步骤 5 已生成候诊票；医生排班匹配 | `QueueTicket` 状态从 `WAITING` 到 `CALLED` / `ACCEPTED`；接诊绑定当前挂号 | 医生工作台加载当前 `visitCaseId`；患者至少可在挂号记录看到候诊票，完整患者只读队列需补契约 | `call-next` 和 `accept` 返回同一 `ticketId`；医生 `visit-overviews` 可见该病例 | 模块验证可 fixture 已支付候诊票；全流程必须来自步骤 5 | 医生端本地选中患者即接诊；患者端调用无权限医生队列；未创建候诊票却进入医生工作台 |
| 7 | 病历首页 | 医生 | 医生病历首页 / 门诊确诊页 | `GET /api/outpatient/visit-cases/{visitCaseId}/medical-record-home`；`outpatient-service` | 步骤 6 接诊后有 `visitCaseId` | 聚合 `visitCase`、患者摘要、初诊、诊断、医嘱、AI 建议、workflowStatus | 病历首页显示真实就诊号、挂号收费关联、医嘱收费状态和已有资料 | 接口返回同一 `visitCaseId` 和 `registrationChargeBillId`；未保存初诊时返回 null 而非默认文案 | 模块验证可 fixture `visitCaseId`；全流程必须沿用步骤 5/6 生成的病例 | 前端硬编码 checklist；无病例首页接口仍显示完整病历；散接口拼本地假状态 |
| 8 | 诊断 | 医生 | 门诊确诊 / 病历首页 | `PUT /api/outpatient/visit-cases/{visitCaseId}/initial-consultation`、`POST /api/outpatient/visit-cases/{visitCaseId}/ai-suggestions`、`POST /api/outpatient/visit-cases/{visitCaseId}/diagnoses`；`outpatient-service`、`ai-service` | 已接诊；可读取预问诊摘要和病历首页 | `InitialConsultation`、`DiagnosisSuggestion`、正式 `Diagnosis` | 病历首页刷新后诊断数增加；后续医嘱/处方引用正式诊断 | 保存初诊和诊断接口返回 ID；再次读取病历首页能看到诊断 | 可 fixture AI 建议文本；正式诊断必须医生确认接口生成 | AI 建议直接当正式诊断；前端只显示本地表单内容；未刷新病历首页 |
| 9 | 检查/检验/处置医嘱 | 医生 | 检查申请 / 检验申请 / 处置申请 | `POST /api/outpatient/visit-cases/{visitCaseId}/medical-orders/confirm`；`outpatient-service` 同步/事件驱动建收费单，发布 `MedicalOrderConfirmedEvent` | 步骤 8 已有正式诊断；catalog 中存在启用项目 | `MedicalOrder`，`orderType=EXAMINATION/LAB_TEST/TREATMENT`，`chargeBillId`，医嘱确认事件 | 收费员/患者能查询医嘱收费单；执行端尚不应有任务，直到缴费成功 | 接口返回医嘱 ID、类型、金额、`chargeBillId`；病历首页 `orderChargeLinked` 更新 | 可 fixture catalog 项目；不能 fixture 医嘱用于主链路 | 只在前端数组加入项目；无收费单仍进入执行；AI 医嘱建议直接发布确认事件 |
| 10 | 医嘱缴费 | 患者 / 收费员 | 患者缴费入口 / 收费员工作台 | `POST /api/billing/charge-bills/{id}/pay`；`billing-service` 发布 `PaymentSucceededEvent(EXAMINATION/LAB_TEST/TREATMENT)`；`medical-tech-service`、`treatment-service` 消费 | 步骤 9 的医嘱收费单未支付 | 支付记录、医嘱支付读模型、医技任务或处置任务 | 医技/处置工作台任务列表出现对应任务；病历首页费用状态刷新 | 支付返回 `paymentRecordId`；`GET /api/medical-tech/tasks` 或 `GET /api/treatment/tasks` 可按 `visitCaseId/orderId` 查任务 | 模块验证可 fixture 已支付医嘱单；全流程必须真实支付触发任务创建 | 医生端标记已缴费但 billing 无记录；执行端手工新建任务绕过支付事件 |
| 11 | 检查/检验/处置执行 | 检查医生 / 检验医生 / 处置人员 | 检查队列 / 检验队列 / 处置队列 | `GET /api/medical-tech/tasks`、`POST /api/medical-tech/tasks/{id}/accept|sample-collect|start|complete|final-result`；`GET /api/treatment/tasks`、`POST /api/treatment/tasks/{id}/accept|start|execution-records|complete`；`medical-tech-service`、`treatment-service` | 步骤 10 已支付并生成任务 | `MedicalTechTask` 最终结果，或 `TreatmentExecutionTask` 和执行记录；完成事件和归档 readiness 更新 | 医生端可查结果；病案检查不再因该任务 blocking | 任务状态按后端返回推进；最终结果/执行记录可再次查询；完成事件进入 outbox 或读模型 | 模块验证可 fixture 已支付任务；全流程必须来自步骤 10 | 一键固定结果；AI 初步报告未经人工复核即当最终结果；无任务状态条件更新 |
| 12 | 结果回流医生端 | 医生 | 医生结果查看 / 病历首页 | `GET /api/medical-tech/visit-results?visitCaseId=`、`GET /api/treatment/tasks?visitCaseId=` 或病历首页聚合；`outpatient-service` 读模型/执行服务事实 | 步骤 11 至少一个检查/检验/处置完成 | 医生端可见最终报告、附件/摘要、处置执行记录 | 医生可基于结果继续诊断、处方或归档前检查 | 使用同一 `visitCaseId` 查询到步骤 11 的最终结果 ID 和摘要 | 模块验证可 fixture 已完成结果；全流程必须沿用当前 `visitCaseId` | 医生端显示静态“结果正常”；结果只存在执行端本地页面，医生端不可查 |
| 13 | 处方开立、AI 审核、医生确认 | 医生 | 开立处方 | `POST /api/prescriptions`、`POST /api/prescriptions/{id}/ai-review`、`POST /api/prescriptions/{id}/confirm`；`prescription-service`、`ai-service`、`catalog-service` 模板/药品 | 已有 `visitCaseId` 和正式诊断；药品/模板可用 | `PrescriptionDraft`、当前版本 `PrescriptionAiReviewRecord(reviewStatus=READY_FOR_CONFIRM)`、已确认处方、处方收费单 | 患者端可见处方；收费单可查；缺失/过期 AI 审核时确认被拒绝 | 确认接口传入当前版本匹配 `aiReviewRecordId`；返回 `chargeBillId` 和处方状态 | 可 fixture 药品、模板、AI 审核低风险输出；不能 fixture 确认记录 | 医生跳过 AI 审核直接确认；AI 审核旧版本仍允许确认；前端把草稿当已确认 |
| 14 | 处方缴费 | 患者 / 收费员 | 患者缴费 / 收费员工作台 | `POST /api/billing/charge-bills/{id}/pay`；`billing-service -> prescription-service -> pharmacy-service` 事件链：`PaymentSucceededEvent(PRESCRIPTION)`、`PrescriptionPaidEvent` | 步骤 13 已确认处方并生成处方收费单 | 支付记录、处方支付读模型、`PrescriptionPaidEvent`、药房待发药单 | 药房待发药列表出现该处方；患者处方显示已支付/待取药 | 支付返回成功；`GET /api/pharmacy/dispense-orders?status=WAITING` 或 `/mine` 可查同一 `prescriptionId` | 模块验证可 fixture 已确认待支付处方；全流程必须真实支付触发药房单 | 药房直接消费处方支付事件建单；无 `PrescriptionPaidEvent` 仍有待发药；前端本地改支付状态 |
| 15 | 药房发药 | 药师 | 药房发药 | `GET /api/pharmacy/dispense-orders`、`POST /api/pharmacy/dispense-orders/{id}/prepare`、`POST /api/pharmacy/dispense-orders/{id}/dispense`；`pharmacy-service` | 步骤 14 已创建待发药单；库存可满足或明确库存模拟规则 | `DispenseOrder` 从 `WAITING/PREPARING/PREPARED` 到 `DISPENSED`，库存交易/读模型 | 患者取药状态可查；病案归档不再因处方未发药 blocking | 发药接口返回 `DISPENSED`；`/api/pharmacy/dispense-orders/mine` 可查；病案检查通过发药项 | 模块验证可 fixture 待发药单；全流程必须来自步骤 14 | 只点击完成不调用后端；未配药直接发药且无状态检查；库存/退药风险被静默忽略 |
| 16 | 病案归档 | 医生 / 病案人员 | 病案管理 / 医生病历归档入口 | `POST /api/medical-record/generate`、`POST /api/medical-record/save`、`POST /api/case-archives/check`、`POST /api/case-archives/archive`；`medical-record-service` 实时查事实源，必要时通知 `notification-service` | 挂号/医嘱/处方均已支付；检查/检验/处置完成；处方已发药；正式病历存在 | `MedicalRecord(CONFIRMED)`、归档检查结果、`CaseArchive`、`CaseArchivedEvent`、归档通知请求或 warning | 医生端归档状态完成；患者端病历列表可见；通知列表或 warning 可解释 | `check` 返回 `READY` 或仅 warning；`archive` 返回归档 ID/状态；阻塞项未完成时必须失败 | 模块验证可 fixture 可归档材料；全流程必须实时校验步骤 5-15 事实 | 前端 checklist 勾选绕过后端；blocking 未完成仍归档；通知失败被当作无风险成功 |
| 17 | 患者端可见电子病历和通知 | 患者 | 患者电子病历 / 通知中心 | `GET /api/medical-record/list`、`GET /api/medical-record/detail`、`GET /api/outpatient/visit-overviews/mine`、`GET /api/notifications` 或 `/api/notifications/pull`、`/ws/notifications`；`medical-record-service`、`outpatient-service`、`notification-service` | 步骤 16 归档成功；患者 token 可用 | 患者可见病历读模型、通知落表/游标补拉状态、已读状态 | 患者端看到同一 `visitCaseId`/病历详情和归档/取药/高风险等通知 | 患者 token 查询到归档记录；通知 REST 或 WebSocket/pull 返回对应通知；权限隔离有效 | 模块验证可 fixture 已归档病历和通知；全流程必须查询步骤 16 产生的记录 | 医生端归档成功后患者端无数据仍宣称完成；通知只弹 toast 不落表；患者可读他人病历 |

## 主链路必须真实端到端

完整全流程 smoke 必须按同一个患者、`registrationId`、`visitCaseId` 串行跑通 17 步，不允许在步骤 4 之后用中间 fixture 替代链路事实。尤其必须真实端到端验证：

- 步骤 4 -> 5：挂号同步建收费单，挂号支付后生成候诊票和 `VisitCase`。
- 步骤 5 -> 6 -> 7：队列叫号/接诊后，医生端读取同一个病历首页。
- 步骤 9 -> 10 -> 11：医生确认医嘱后，支付事件生成医技/处置任务。
- 步骤 11 -> 12：执行完成后，医生端能查询最终结果或执行记录。
- 步骤 13 -> 14 -> 15：处方 AI 审核、医生确认、处方支付、`PrescriptionPaidEvent` 建药房待发药单并完成发药。
- 步骤 16 -> 17：归档实时校验上游事实，归档后患者端能读病历和通知。

## 可 fixture 进入的边界

以下 fixture 允许用于“主链路起点准备”或“模块级验证”，但必须在报告里标明不是完整全流程：

- 账号和权限：患者、医生、收费员、检查医生、检验医生、处置人员、药师、管理员测试账号。
- 基础资料：科室、医生档案、正式排班、药品、处方模板、检查/检验/处置项目、收费价格。
- AI/RAG：症状文本、知识库种子、AI 降级开关、低风险处方审核输出、病历生成 draft 内容。
- 中间状态模块验证：已支付挂号单、已支付医嘱任务、待发药处方、可归档病案材料可以用于单模块调试；不能用于声明 17 步全流程完成。
- 通知：通知模板或通道占位可 fixture；通知落表、补拉和患者权限读取必须真实验证。

## 必须标出的缺口和决策项

- 患者只读队列查询：当前患者端可通过挂号记录观察 `queueTicketId`，但若验收要求患者查看完整队列位置/叫号状态，需要新增或确认患者可访问的只读队列 API，而不是复用医生队列权限。
- registration 已支付退号退款终态推进：收费退款事实来自 `billing-service`，但已支付退号后 registration 终态如何消费退款成功事件仍需主 Agent 决策；全流程正向 smoke 可先不覆盖退号，退款负例需单列。
- `notification-service` 是否消费通用 `CaseArchivedEvent`：当前可通过 medical-record 内部通知发布形成最小闭环；若要求事件订阅式通用消费，需要明确 producer 矩阵和幂等策略。
- pharmacy 发药/退药确认风险：正向发药必须验证状态条件更新；退药、退款、库存反冲属于扩展/负向链路，不能影响正向发药已闭环的判定，但必须在完整交付风险里保留。
- 运行态验收环境：全流程 smoke 需要单一 Compose 项目、真实端口、可逆测试数据和清理策略，避免与并行 Agent worktree 互相污染。

## 最低验收证据包

- 一份按顺序记录的 17 步流水，包含 `patientId`、`registrationId`、`chargeBillId`、`paymentRecordId`、`queueTicketId`、`visitCaseId`、`medicalOrderId`、执行任务 ID、`prescriptionId`、`dispenseOrderId`、`medicalRecordId`、`caseArchiveId`。
- 每个跨服务步骤至少有一个刷新后读模型或查询接口证据，不能只保存命令响应。
- 每个收费动作有 `billing-service` 支付记录和下游状态变化证据。
- 每个 AI 动作标明是正式 AI、降级、fixture，且正式业务结论必须有人类角色确认。
- 归档检查保留 blocking/warning 结果；blocking 未完成时必须证明归档失败。
- 患者端最终截图或接口响应必须使用患者 token 查询病历和通知。

## 执行记录

### 2026-06-27 13:55

- 操作人：Codex Wave2 子 Agent：全流程业务契约
- 当前分支：`meilingluo/wave2-flow-contract`
- 当前状态：已新增全流程契约文档
- 已做事项：
  - 已读取 Wave2 prompt、Wave1 患者/收费/医生/执行/病案执行记录、技术设计核心链路和当前 API/controller 路由。
  - 已定义 17 步主链路验收表、fixture 边界、必须真实端到端的跨服务段和需主 Agent/用户决策项。
- 下一步：
  - 由 fixture 策略、smoke 设计、fixture API audit 和 harness extension 子 Agent 使用本文档作为共同验收口径。
