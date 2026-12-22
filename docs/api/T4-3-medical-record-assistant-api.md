# T4-3 AI 病历助手 API 接口文档

> 对齐代码：`AiAgentController.java`、`agent/MedicalRecordAgentService.java`、
> `dto/MedicalRecordAssistRequest.java`、`dto/MedicalRecordConfirmRequest.java`、
> `dto/MedicalRecordContentRequest.java`、`agent/AiAgentResponse.java`、`tool/ToolCallTrace.java`。
> 下游写入使用 `medical-record-service` 内部接口
> `/api/internal/medical-record/ai-save-and-archive` 与 `/archive-readiness-preview`，
> 仅允许 `ai-service` 服务令牌调用。

## 1. 接口清单

| # | 方法 | 路径 | 鉴权角色 | 幂等要求 | 作用 |
| --- | --- | --- | --- | --- | --- |
| 1 | `POST` | `/api/ai/agent/medical-record/assist` | `DOCTOR`（本人接诊）/ `ADMIN`（指定接诊医生） | 无 | Phase A：检查规则、资料、来源和归档条件，生成草稿或提示复核 |
| 2 | `POST` | `/api/ai/agent/medical-record/confirm` | `DOCTOR` / `ADMIN`（且为待办发起者） | 必须 `Idempotency-Key` | Phase B：Java 直接调用受审计的 `saveAndArchiveMedicalRecord`，保存归档或续接；无需模型（`DIRECT_TOOL`） |
| 3 | `GET` | `/api/ai/agent/medical-record/rules` | `DOCTOR` / `ADMIN` | 无 | 返回启用规则数组，包含编码、版本、名称、必填字段、步骤及启用标志；其他角色 403 `仅医生和管理员可查看病历规则` |
| 4 | `GET` | `/api/medical-records/visit-cases/{visitCaseId}/archive-status` | `DOCTOR`（本人接诊）/ `ADMIN` | 无 | 病历服务只读回查，字段与 `archivePreview` 一致，省略 `available`；无正式病历时 `recordConfirmed=false` |
| 5 | `GET` | `/api/medical-records/{recordId}/clinical-graph` | `DOCTOR`（本人接诊）/ `ADMIN` / `ROOT` / `PATIENT`（本人且白名单脱敏） | 无 | 确定性临床推理图谱 + ICD-10 候选编码（`source=SAVED_RECORD`）；只读不回填病历；患者响应剔除 `CONFLICT`/`DIFFERENTIAL`/`consistencyScore`/`differentialDiagnoses` |
| 6 | `POST` | `/api/medical-records/clinical-graph/preview` | `DOCTOR` / `ADMIN` / `ROOT` | 无 | 未保存 8 字段病历草稿实时预览临床推理图谱 + ICD-10 候选编码（`source=DRAFT_PREVIEW`），零外部 LLM 调用，其他角色返回 `403` |

- 网关：`http://127.0.0.1:8080`；直连：`http://127.0.0.1:8112`。
- 响应统一 `Result` 包装。

## 2. 认证、角色与归属

- `Authorization: Bearer <accessToken>`，医生账号 `doctor_resp_demo / password`。
- 只允许 `DOCTOR` / `ADMIN`，其他角色 403 `role <ROLE> cannot access the AI medical record assistant`。
- 不接受 `patientId`：患者、接诊医生、科室由真实 `visitCaseId` 反查。
- `DOCTOR` 的 JWT `staffId` 必须等于 `visitCase.doctorStaffId`；`ADMIN` 必须提供与病例一致的
  `targetDoctorStaffId`。
- 可用诊疗规则（`ai_clinical_rule` 种子，`enabled=true`）：

| `clinicalRuleCode` | 名称 | 必填字段 |
| --- | --- | --- |
| `OUTPATIENT_FIRST_VISIT`（默认） | 门诊初诊诊疗规则 | `chiefComplaint/presentIllness/pastHistory/physicalExam/auxiliaryExamSummary/treatmentSummary/diagnosis/treatmentAdvice` |
| `FOLLOW_UP_VISIT` | 门诊复诊诊疗规则 | `chiefComplaint/presentIllness/pastHistory/physicalExam/auxiliaryExamSummary/diagnosis/treatmentAdvice` |
| `CHRONIC_DISEASE_MANAGEMENT` | 慢性病管理诊疗规则 | `chiefComplaint/pastHistory/physicalExam/auxiliaryExamSummary/diagnosis/treatmentAdvice` |

### 2.1 `Idempotency-Key` 与一次性 `confirmationToken`

- `assist` 不需要幂等键，不会写正式病历。规则冲突时先返回规则复核提示，无模型请求或待办。
- `confirm` 必须带 `Idempotency-Key`：非空白、`≤ 128` 字符，建议 `agent-emr-<visitCaseId>-<时间戳>`。
- `confirmationToken` 一次性、绑定发起医生与待办；服务端只存加盐哈希。重放返回 `409`，错误 token
  返回 `403`。待办 15 分钟过期，执行租约 60 秒；归档成功后不接受同一 token 再次归档。
- 归档阻塞时，服务端会签发新的 `ARCHIVE_EXISTING_RECORD` 待办；新待办有独立 token，原 token 已消费。

## 3. 两阶段 `pendingAction` 时序

```text
医生                              ai-service                         medical-record-service
 | POST /medical-record/assist          |                                      |
 |------------------------------------->| resolveClinicalRule（真实规则）       |
 |                                      | getVisitClinicalBundle（真实门诊）    |
 |                                      | getVisitPrescriptions（真实处方）     |
 |                                      | previewArchiveReadiness（归档预检）   |
 |<-------------------------------------| medicalRecordContent(8 字段)          |
 |                                      | + SAVE_AND_ARCHIVE_RECORD 待办(15min) |
 | POST /medical-record/confirm         |                                      |
 | Idempotency-Key + pending/token      | 1) owner/role/token/actionType 校验   |
 | + content?（可选，逐字段覆盖）        | 2) PENDING -> EXECUTING (60s 租约)    |
 |------------------------------------->| 3) saveAndArchiveMedicalRecord ----->| 保存 + 归档
 |                                      |    幂等键 agent:{pendingActionId}:emr |
 |                                      | 4) ARCHIVED -> CONSUMED              |
 |<-------------------------------------| MEDICAL_RECORD_ARCHIVED              |
 |                                      | recordId/recordNo/archiveNo          |
```

关键规则：

1. 正常生成时签发 `SAVE_AND_ARCHIVE_RECORD`，允许先补录再确认。发现已有正式病历时签发 `ARCHIVE_EXISTING_RECORD`，客户端应先回读正式版本；已归档则不签发待办。
2. 首次确认时 `content` 的非空文本覆盖服务端草稿，省略、`null` 和空白保留原值。明确删除使用 `clearFields`。合并后主诉、诊断必须非空；可纠正的编辑错误返回 400，待办仍可在有效期内使用。
3. `saveAndArchiveMedicalRecord` 入参被刻意忽略，实际写入使用服务端快照 `content` + 医生本次调整合并结果；
   客户端不能在此阶段替换就诊人/医生/规则。
4. 若下游返回 `SAVED_PENDING_ARCHIVE`（例如检查/检验未完成、病历首页未确认），服务端先消费原待办，
   再签发 `ARCHIVE_EXISTING_RECORD` 续接待办；续接只重试归档，绝不会重复保存病历。
5. 待办 TTL 15 分钟，执行租约 60 秒；重放/过期返回 409；归档后的病历是审计证据，公开 API **不提供删除**。
6. 归档成功要求阶段、`status=ARCHIVED`、病历号和归档号一致。仅有编号或 `CHECKED` 不代表已归档。响应丢失后先查询上述只读状态接口，避免用会写入状态的 `/api/case-archives/check` 刷新。
7. 内部预检和保存响应均携带正式病历的 `recordVersion`（无记录时为空，0 有效）。AI 服务使用 `CREATE_AND_ARCHIVE` 创建，续接用 `ARCHIVE_EXISTING` 加快照中的 `expectedRecordId`、`expectedVersion`，不附正文。已有记录被其他入口抢先保存或版本不符返回 409，须重新读取并核对。旧版内部请求未提供 `operation` 时保留原逻辑。

## 4. 请求字段

### 4.1 `POST /api/ai/agent/medical-record/assist`

| 字段 | 类型 | 必填 | 约束 | 说明 |
| --- | --- | --- | --- | --- |
| `visitCaseId` | `Long` | 是 | `@NotNull @Positive` | 真实就诊病例 |
| `targetDoctorStaffId` | `Long` | `ADMIN` 必填 | `@Positive` | 接诊医生 staffId |
| `clinicalRuleCode` | `String` | 否 | `≤ 64` | 默认 `OUTPATIENT_FIRST_VISIT`；不存在/停用分别 404/409 |
| `doctorIntent` | `String` | 否 | `≤ 2000` | 医生本次书写意图 |
| `ruleConfirmed` | `boolean` | 否 | 默认 `false` | 明确选择规则后，和 `clinicalRuleCode` 一起提交以确认意图冲突 |

当识别到的规则与所选或默认规则不一致，返回 `stage=MEDICAL_RECORD_RULE_REVIEW`，`structuredData` 中有 `visitCaseId`、`selectedRuleCode`、`suggestedRuleCode`，此时无审计 ID 和待办。医生确认后重新调用 `assist`。未指明特殊意图沿用初诊；未接入历史报告时，比较步骤只说明缺失依据。

书写意图识别（`MedicalRecordWorkflowPlanner#suggestRule`）规则：

- 依次匹配「慢病 / 慢性病管理」→ `CHRONIC_DISEASE_MANAGEMENT`、「复诊 / 复查随访」→ `FOLLOW_UP_VISIT`、「初诊 / 首次就诊」→ `OUTPATIENT_FIRST_VISIT`；
- **否定语境守卫**：关键词前 6 个字符内（去除空白与 `，,。；;、` 后）若以 `否认 / 没有 / 不是 / 不按 / 不以 / 并非 / 无需 / 无须 / 排除 / 不 / 无 / 未 / 没 / 非` 结尾，该次出现不计为肯定意图，避免「无慢病史」「否认复诊」被误判为规则冲突；
- **已归档就诊跳过规则复核**：`assist` 在判断意图冲突前只读预检归档状态（`isAlreadyArchived` → `previewArchiveReadiness`），若本次就诊已 `ARCHIVED`，即使意图与规则不一致也不再返回 `MEDICAL_RECORD_RULE_REVIEW` 早退（预检异常时按未归档处理，保持原有冲突提示）。

示例：

```json
{
  "visitCaseId": 123,
  "clinicalRuleCode": "OUTPATIENT_FIRST_VISIT",
  "doctorIntent": "按初诊规则补齐现病史与治疗意见"
}
```

### 4.2 `POST /api/ai/agent/medical-record/confirm`

| 字段 | 类型 | 必填 | 约束 | 说明 |
| --- | --- | --- | --- | --- |
| `pendingActionId` | `String` | 是 | `@NotBlank ≤ 64` | Phase A 待办 |
| `confirmationToken` | `String` | 是 | `@NotBlank ≤ 128` | 一次性 token |
| `content` | `MedicalRecordContentRequest` | 否 | 八字段对象 | 首次确认时调整；续接禁止携带正文 |
| `clearFields` | `String[]` | 否 | 最多 8 个字段名 | 仅首次确认；不得含主诉、诊断、未知字段或同时修改的字段。例如 `{"clearFields":["treatmentSummary"]}` |

`MedicalRecordContentRequest`（八字段与 `medical-record-service` 完全一致）：

| 字段 | 草稿质检上限（字符 / UTF-8 字节） | 合并后必填 | 确认提交超限 |
| --- | --- | --- | --- |
| `chiefComplaint` | ≤ 2000 字符 / ≤ 6000 字节 | 是 | 400 `VALIDATION_FAILED`：`主诉超过 2000 字符，请精简后再确认`（DTO 另有 `@Size(max=2000)`） |
| `presentIllness` | ≤ 1500 字符 / ≤ 4500 字节 | 否 | 400 `VALIDATION_FAILED`：`字段 presentIllness 超过 1500 字符，请精简后再确认` |
| `pastHistory` | ≤ 1500 字符 / ≤ 4500 字节 | 否 | 400 `VALIDATION_FAILED`：`字段 pastHistory 超过 1500 字符，请精简后再确认` |
| `physicalExam` | ≤ 1500 字符 / ≤ 4500 字节 | 否 | 400 `VALIDATION_FAILED`：`字段 physicalExam 超过 1500 字符，请精简后再确认` |
| `auxiliaryExamSummary` | ≤ 1500 字符 / ≤ 4500 字节 | 否 | 400 `VALIDATION_FAILED`：`字段 auxiliaryExamSummary 超过 1500 字符，请精简后再确认` |
| `treatmentSummary` | ≤ 1500 字符 / ≤ 4500 字节 | 否 | 400 `VALIDATION_FAILED`：`字段 treatmentSummary 超过 1500 字符，请精简后再确认` |
| `diagnosis` | ≤ 512 字符 / ≤ 1600 字节 | 是 | 400 `VALIDATION_FAILED`：`诊断超过 512 字符，请精简后再确认` |
| `treatmentAdvice` | ≤ 1500 字符 / ≤ 4500 字节 | 否 | 400 `VALIDATION_FAILED`：`字段 treatmentAdvice 超过 1500 字符，请精简后再确认` |

> 上限由两处实现，语义不同：**草稿生成阶段**由 `MedicalRecordQualityChecker#check` 同时校验字符与 UTF-8
> 字节上限，超限时按码点截断到同时满足两个上限，并记录 `qualityIssues`（`code: "TOO_LONG"`）；
> **确认提交阶段**由 `MedicalRecordAgentService#reviewedContent` 只按字符上限校验（主诉 2000 / 诊断 512 /
> 其余 6 个可选字段 1500），超限直接返回 `400 VALIDATION_FAILED`，不再截断。`presentIllness`/`pastHistory`/
> `physicalExam`/`auxiliaryExamSummary`/`treatmentSummary`/`treatmentAdvice` 即 `OPTIONAL_CONTENT_FIELDS`。

Header：

| Header | 必填 | 约束 |
| --- | --- | --- |
| `Authorization` | 是 | `Bearer <DOCTOR/ADMIN JWT>` |
| `Idempotency-Key` | 是 | 非空白，`≤ 128`；建议 `agent-emr-<visitCaseId/时间戳>` |
| `X-Trace-Id` | 否 | 透传到下游与工具审计 |

## 5. 响应字段

| 字段 | 说明 |
| --- | --- |
| `recordId` | AI 交互审计记录 ID |
| `scenario` | 固定 `MEDICAL_RECORD_ASSISTANT` |
| `stage` | `MEDICAL_RECORD_RULE_REVIEW` / `MEDICAL_RECORD_ASSIST` / `MEDICAL_RECORD_ARCHIVED` / `MEDICAL_RECORD_SAVED_PENDING_ARCHIVE` |
| `reply` | 自然语言说明；具体阻断原因读取 `blocking` 中的 `message` |
| `structuredData` | 见 5.1 / 5.2 |
| `pendingAction` | Phase A 与阻塞续接时返回；`actionType` 为 `SAVE_AND_ARCHIVE_RECORD` 或 `ARCHIVE_EXISTING_RECORD` |
| `toolCalls` | 工具审计轨迹 |
| `ragHits` | Phase A 的 RAG 命中；confirm 为空 |
| `mode` | 生成：`SPRING_AI` / `DEGRADED`；规则复核提示和确定性确认：`DIRECT_TOOL`，不计入模型调用量 |

### 5.1 Phase A `MEDICAL_RECORD_ASSIST` 的 `structuredData`

| 字段 | 说明 |
| --- | --- |
| `visitCaseId` | 真实就诊 ID |
| `patientName` / `departmentName` | 来自就诊病例的最小患者/科室信息（可选） |
| `clinicalRule` | `ruleCode/version/name/requiredFields/workflowSteps/enabled` |
| `workflowTrace` | 业务核对步骤数组 `[{step,label,status,reason}]`，区分缺资料、待医生复核、失败、阻断与完成 |
| `fieldEvidence` | 以八字段为键，值为 `[{source,ref}]`；无依据时为空数组 |
| `qualityIssues` | `[{field,code,message}]`：`NO_SOURCE`（无来源）、`SCOPE_MISMATCH`（归属不符已排除）、`UNCONFIRMED_REPORT`（报告未复核）、`PRESCRIPTION_EXCLUDED`（处方已排除）、`MISSING_ITEMS`/`MISSING_DOSAGE`（处方缺项/缺剂量）、`TOO_LONG`（超长已按码点截断）、`NEGATION_CONFLICT`/`VALUE_CONFLICT`/`TREATMENT_CONFLICT`/`UNSUPPORTED_CONTENT`（模型表述与原文冲突，已保留原始依据） |
| `medicalRecordContent` | 八字段草稿（`Map<String,String>`） |
| `contentFields` | 固定八字段顺序 |
| `missingFields` | 相对当前规则缺少的必填字段 |
| `prescriptions` | 本次就诊真实处方列表（用于治疗小结/用药医嘱） |
| `archivePreview` | `available/visitCaseId/recordConfirmed/recordId/recordNo/recordVersion/recordStatus/archiveStatus/archiveId/archiveNo/externalBlocking/warnings`；`available=false` 时状态未知 |
| `degraded` | 是否降级 |
| `ragHit` / `toolWarnings` | RAG 命中与工具告警 |
| `pendingActionId/pendingActionType/pendingActionExpiresAt/pendingActionPayloadSummary` | 待办信息 |

### 5.2 `MEDICAL_RECORD_ARCHIVED` / `MEDICAL_RECORD_SAVED_PENDING_ARCHIVE` 的 `structuredData`

| 字段 | 说明 |
| --- | --- |
| `pendingActionId` / `actionType` | 阻断时 ID 指向新待办；`actionType` 为本次已执行动作。下一次确认使用顶层 `pendingAction` |
| `visitCaseId` / `patientId` / `doctorStaffId` | 服务端快照中的真实归属 |
| `status` | 下游返回状态：`ARCHIVED` 或 `SAVED_PENDING_ARCHIVE` |
| `archived` | 是否已归档 |
| `recordId` / `recordNo` | **真实病历 ID / 病历号** |
| `archiveId` / `archiveNo` | **归档 ID / 归档号**（材料检查时可能已分配） |
| `recordVersion` / `savedNow` | 写入后的正式病历版本、是否本次新建（续接为 `false`） |
| `blocking` / `warnings` | 阻塞项/告警项：`{severity,code,message}` |
| `clinicalRuleCode` / `clinicalRuleVersion` | 本次规则 |
| `content` | 首次创建的最终八字段内容；续接不返回正文，按 `structuredData.recordId` 查询正式记录 |
| `followUpPendingActionId` | 阻塞时出现，指向 `ARCHIVE_EXISTING_RECORD` 续接待办 |
| `archiveRequiresFollowUp` | 是否需要继续归档 |

> 注意 `recordId` 是**下游病历 ID**，而响应顶层 `recordId` 是**AI 审计记录 ID**，两者不同。
> 演示/报告中的“病历号、归档号”取 `structuredData.recordNo/archiveNo`。

### 5.3 T4-3 专属 60KB UTF-8 持久化副本守卫

`ai_interaction_record.result_json`、`ai_pending_action.result_json` 均为 MySQL `TEXT`（上限 64KB）。
T4-3 为超长临床文本增加了**持久化副本守卫**，只约束写入数据库的副本，**不影响 HTTP 响应的完整契约**：

- `MAX_PERSISTED_JSON_BYTES = 60_000`（UTF-8 字节），由 `MedicalRecordAgentService` 的
  `fitAssistPersistedResult` / `fitConfirmPersistedResult` / `fitPendingPayload` 实施；
- `assist`：HTTP 响应仍返回完整 `structuredData`；落库副本超限时依次裁剪 `prescriptions[].items`、按
  `{512,50}`/`{128,10}`/`{32,3}`/`{0,0}` 的长度/条数上限收缩非 `medicalRecordContent` 字段，并保留所有契约键；
- `confirm`：HTTP 响应仍返回完整结果；`ai_pending_action.result_json` 与审计记录使用裁剪后的同一份副本，
  `content` 文本按 `1000/512/256/128/64/0` 字符逐级截断后再收缩其它字段；
- 发给 `AiPendingActionService` 的 payload 也先经 `fitPendingPayload` 控制在 60,000 字节内，保证服务端哈希的
  就是最终持久化的 JSON。

> 该守卫只针对 T4-3 审计副本；病历正文本身仍由 5.1 节所述的八字段上限与 `medical-record-service` 的持久化约束保证。

## 6. Tool Calling 工具 Schema 与 PII

| 工具 | 输入 Schema | 阶段 | 行为 |
| --- | --- | --- | --- |
| `resolveClinicalRule` | `{"type":"object","properties":{"ruleCode":{"type":"string","description":"诊疗规则编码，默认 OUTPATIENT_FIRST_VISIT"}}}` | A | 从 `ai_clinical_rule` 解析真实规则（版本/必填字段/流程），不存在 404、停用 409 |
| `getVisitClinicalBundle` | `{"type":"object","properties":{}}` | A | 读取真实门诊病历、诊断、医嘱、过敏/既往史、检查检验最终结果 |
| `getVisitPrescriptions` | `{"type":"object","properties":{}}` | A | 读取本次就诊真实处方，用于治疗小结与用药医嘱 |
| `previewArchiveReadiness` | `{"type":"object","properties":{}}` | A | 归档预检：病历是否确认、归档状态、外部阻塞项 |
| `saveAndArchiveMedicalRecord` | `{"type":"object","properties":{}}` | B | 入参忽略；使用服务端快照+医生调整内容调 `ai-save-and-archive`，幂等键 `agent:{pendingActionId}:emr` |

- 所有工具经 `AuditingToolCallback` 记录轨迹。只读工具在返回页面和写入交互审计时仅保留工具名、状态、耗时及通用摘要，避免泄露临床原文。
- 模型输入不包含 `patientId`、患者姓名、医生 ID；模型只能通过工具读取临床事实。
- `structuredData.patientName` 是页面展示必要的业务字段，演示截图时使用演示患者。

## 7. 错误码表

| HTTP | `code` | 触发场景 |
| --- | --- | --- |
| 400 | `VALIDATION_FAILED` | `visitCaseId` 缺失/非正；`ADMIN` 未传 `targetDoctorStaffId`；`clinicalRuleCode` 超长；`Idempotency-Key` 缺失/超长；`content` 合并后 `chiefComplaint` > 2000 字符、`diagnosis` > 512 字符或任一可选字段 > 1500 字符；`clearFields` 含主诉/诊断/未知字段或与本次修改字段冲突；续接归档携带 `content` 或 `clearFields` |
| 401 | `AUTH_REQUIRED` | JWT 缺失/过期/无效 |
| 403 | `FORBIDDEN` | 非 `DOCTOR/ADMIN`；医生操作他人病例；`ADMIN` 目标医生不符；待办不属于当前账号/角色/医生；token 或 payload 签名不匹配 |
| 404 | `NOT_FOUND` | 病例不存在；诊疗规则不存在；`pendingActionId` 不存在 |
| 409 | `STATE_CONFLICT` | 诊疗规则停用；待办已消费/失败/过期/正在执行；payload 与目标就诊不一致；下游病历状态冲突；归档条件不满足且无法续接 |
| 503 | `DOWNSTREAM_UNAVAILABLE` | 门诊临床资料/病历/处方/模型不可用；`saveAndArchiveMedicalRecord` 未返回结果 |
| 500 | `INTERNAL_ERROR` | 工具未注册、规则 JSON 非法、序列化失败等 |

## 8. 可直接运行的 curl 示例

```bash
BASE_URL=http://127.0.0.1:8080
DOCTOR_TOKEN="<doctor_resp_demo 的 accessToken>"
VISIT_CASE_ID="<医生名下真实 visitCaseId>"
TS=$(date +%s)
AUTH=(-H "Authorization: Bearer $DOCTOR_TOKEN" -H 'Content-Type: application/json')
```

### 8.1 Phase A：病历草稿与归档预检

```bash
curl -s -X POST "$BASE_URL/api/ai/agent/medical-record/assist" "${AUTH[@]}" \
  -H "X-Trace-Id: doc-emr-${TS}" \
  -d "{\"visitCaseId\":${VISIT_CASE_ID},\"clinicalRuleCode\":\"OUTPATIENT_FIRST_VISIT\",
       \"doctorIntent\":\"doc_${TS} 按初诊规则生成病历\"}" \
  | tee /tmp/emr-assist.json \
  | jq '{code,stage:.data.stage,mode:.data.mode,rule:.data.structuredData.clinicalRule.ruleCode,
         missing:.data.structuredData.missingFields,archivePreview:.data.structuredData.archivePreview,
         content:.data.structuredData.medicalRecordContent,pendingAction:.data.pendingAction,
         tools:[.data.toolCalls[]|{toolName,success}]}'
```

### 8.2 Phase B：确认保存并归档（含阻塞续接）

```bash
PENDING_ID=$(jq -r '.data.pendingAction.pendingActionId' /tmp/emr-assist.json)
CONFIRM_TOKEN=$(jq -r '.data.pendingAction.confirmationToken' /tmp/emr-assist.json)
[ -n "$PENDING_ID" ] && [ "$PENDING_ID" != "null" ] \
  || { echo "未生成待办" >&2; exit 1; }

# 医生调整：只覆盖 diagnosis，其余字段保持服务端草稿
CONTENT=$(jq -c '.data.structuredData.medicalRecordContent
  + {diagnosis: (((.data.structuredData.medicalRecordContent.diagnosis // "") + "；doc_'$TS' 复核诊断"))}' \
  /tmp/emr-assist.json)

curl -s -X POST "$BASE_URL/api/ai/agent/medical-record/confirm" "${AUTH[@]}" \
  -H "Idempotency-Key: agent-emr-${TS}" \
  -d "{\"pendingActionId\":\"$PENDING_ID\",\"confirmationToken\":\"$CONFIRM_TOKEN\",
       \"content\":$CONTENT}" \
  | tee /tmp/emr-confirm.json \
  | jq '{code,stage:.data.stage,status:.data.structuredData.status,archived:.data.structuredData.archived,
         recordId:.data.structuredData.recordId,recordNo:.data.structuredData.recordNo,
         archiveNo:.data.structuredData.archiveNo,pendingAction:.data.pendingAction,
         tools:[.data.toolCalls[]|{toolName,success}]}'
```

若 `stage=MEDICAL_RECORD_SAVED_PENDING_ARCHIVE`，用续接待办继续归档：

```bash
PENDING_ID=$(jq -r '.data.pendingAction.pendingActionId' /tmp/emr-confirm.json)
CONFIRM_TOKEN=$(jq -r '.data.pendingAction.confirmationToken' /tmp/emr-confirm.json)
[ -n "$PENDING_ID" ] && [ "$PENDING_ID" != "null" ] \
  || { echo "续接待办缺失" >&2; exit 1; }

curl -s -X POST "$BASE_URL/api/ai/agent/medical-record/confirm" "${AUTH[@]}" \
  -H "Idempotency-Key: agent-emr-archive-${TS}" \
  -d "{\"pendingActionId\":\"$PENDING_ID\",\"confirmationToken\":\"$CONFIRM_TOKEN\"}" \
  | jq '{code,stage:.data.stage,recordNo:.data.structuredData.recordNo,
         archiveNo:.data.structuredData.archiveNo,savedNow:.data.structuredData.savedNow}'
```

> 归档后的电子病历属于审计证据，`medical-record-service` 不提供删除接口；测试请使用独立就诊病例，
> 并保留本次 `recordNo/archiveNo` 作为“已清理/无法清理”的说明。不要为了重复跑而回滚数据库。

## 9. 失败示例

未知诊疗规则：

```json
{"code":"NOT_FOUND","message":"clinical rule not found: UNKNOWN_RULE","data":null}
```

重放已消费待办：

```json
{"code":"STATE_CONFLICT","message":"pending action already finalized: CONSUMED","data":null}
```

缺少 `Idempotency-Key`：

```json
{"code":"VALIDATION_FAILED","message":"Idempotency-Key is required","data":null}
```

## 10. Knife4j / OpenAPI

设置 `OPENAPI_ENABLED=true` 后重启，访问网关 `http://127.0.0.1:8080/doc.html` 选择“AI 服务”，
或直连 `http://127.0.0.1:8112/doc.html` / `/v3/api-docs`。内部 `medical-record-service`
的 `/api/internal/**` 不会出现在公开文档。

## 11. 代码对照速查

| 契约点 | 代码 |
| --- | --- |
| 路径 | `AiAgentController#medicalRecordAssist/Confirm` |
| 两阶段 | `MedicalRecordAgentService#assist/confirm/executeSaveAndArchive` |
| 请求 DTO | `MedicalRecordAssistRequest`、`MedicalRecordConfirmRequest`、`MedicalRecordContentRequest` |
| 八字段 | `CONTENT_FIELDS` |
| 规则 | `ClinicalRuleService#resolve` + `V9_2_0__ai_agent_tool_calling_foundation.sql` 种子 |
| 规则复核早退 | `MedicalRecordAgentService#assist`（`MEDICAL_RECORD_RULE_REVIEW`，已归档就诊经 `isAlreadyArchived` 跳过） |
| 工具名 | `resolveClinicalRule/getVisitClinicalBundle/getVisitPrescriptions/previewArchiveReadiness/saveAndArchiveMedicalRecord` |
| 幂等派生键 | `agent:{pendingActionId}:emr` |
| 下游 | `AiMedicalRecordClient` → `/api/internal/medical-record/ai-save-and-archive` |
| 质检与上限 | `MedicalRecordQualityChecker`（2000/6000、512/1600、1500/4500，`TOO_LONG` 按码点截断） |
| 确认阶段校验 | `MedicalRecordAgentService#reviewedContent`（超限 `400 VALIDATION_FAILED`） |
| 60KB 守卫 | `MedicalRecordAgentService#fitAssistPersistedResult/fitConfirmPersistedResult/fitPendingPayload`（`MAX_PERSISTED_JSON_BYTES = 60_000`） |
| 规则建议 | `MedicalRecordWorkflowPlanner#suggestRule`（否定语境守卫） |
