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
| 1 | `POST` | `/api/ai/agent/medical-record/assist` | `DOCTOR`（本人接诊）/ `ADMIN`（指定接诊医生） | 无 | Phase A：解析诊疗规则、读取临床资料与处方、预览归档条件，生成八字段病历草稿与 `SAVE_AND_ARCHIVE_RECORD` 待办 |
| 2 | `POST` | `/api/ai/agent/medical-record/confirm` | `DOCTOR` / `ADMIN`（且为待办发起者） | 必须 `Idempotency-Key` | Phase B：合并医生修改，Tool Calling 执行 `saveAndArchiveMedicalRecord` 真实保存并归档；被下游检查/检验/未完成文书阻塞时签发 `ARCHIVE_EXISTING_RECORD` 续接待办 |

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

- `assist` 不需要幂等键：每次调用都会生成新的 AI 审计记录与待办，但不会写病历。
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

1. Phase A **必定**签发 `SAVE_AND_ARCHIVE_RECORD` 待办（即使草稿字段不完整），医生可先补录再确认。
2. Phase B 的 `content` 是可选调整：发送的字段覆盖服务端草稿，`null` 字段保留草稿；服务端不会接受八字段之外的字段。
3. `saveAndArchiveMedicalRecord` 入参被刻意忽略，实际写入使用服务端快照 `content` + 医生本次调整合并结果；
   客户端不能在此阶段替换就诊人/医生/规则。
4. 若下游返回 `SAVED_PENDING_ARCHIVE`（例如检查/检验未完成、病历首页未确认），服务端先消费原待办，
   再签发 `ARCHIVE_EXISTING_RECORD` 续接待办；续接只重试归档，绝不会重复保存病历。
5. 待办 TTL 15 分钟，执行租约 60 秒；重放/过期返回 409；归档后的病历是审计证据，公开 API **不提供删除**。
6. 归档成功要求 `status=ARCHIVED` 且 `archiveNo` 非空；若只拿到 `SAVED_PENDING_ARCHIVE`，必须继续续接。

## 4. 请求字段

### 4.1 `POST /api/ai/agent/medical-record/assist`

| 字段 | 类型 | 必填 | 约束 | 说明 |
| --- | --- | --- | --- | --- |
| `visitCaseId` | `Long` | 是 | `@NotNull @Positive` | 真实就诊病例 |
| `targetDoctorStaffId` | `Long` | `ADMIN` 必填 | `@Positive` | 接诊医生 staffId |
| `clinicalRuleCode` | `String` | 否 | `≤ 64` | 默认 `OUTPATIENT_FIRST_VISIT`；不存在/停用分别 404/409 |
| `doctorIntent` | `String` | 否 | `≤ 2000` | 医生本次书写意图 |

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
| `content` | `MedicalRecordContentRequest` | 否 | 八字段对象 | 医生调整；发送的字段覆盖草稿，`null` 保留 |

`MedicalRecordContentRequest`（八字段与 `medical-record-service` 完全一致）：

| 字段 | 约束 |
| --- | --- |
| `chiefComplaint` | `@Size(max=2000)` |
| `presentIllness` | 无额外注解（服务端按临床文本处理） |
| `pastHistory` | 同上 |
| `physicalExam` | 同上 |
| `auxiliaryExamSummary` | 同上 |
| `treatmentSummary` | 同上 |
| `diagnosis` | 同上 |
| `treatmentAdvice` | 同上 |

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
| `stage` | `MEDICAL_RECORD_ASSIST` / `MEDICAL_RECORD_ARCHIVED` / `MEDICAL_RECORD_SAVED_PENDING_ARCHIVE` |
| `reply` | 自然语言说明；阻塞时明确列出未完成文书 |
| `structuredData` | 见 5.1 / 5.2 |
| `pendingAction` | Phase A 与阻塞续接时返回；`actionType` 为 `SAVE_AND_ARCHIVE_RECORD` 或 `ARCHIVE_EXISTING_RECORD` |
| `toolCalls` | 工具审计轨迹 |
| `ragHits` | Phase A 的 RAG 命中；confirm 为空 |
| `mode` | `SPRING_AI` / `DEGRADED` |

### 5.1 Phase A `MEDICAL_RECORD_ASSIST` 的 `structuredData`

| 字段 | 说明 |
| --- | --- |
| `visitCaseId` | 真实就诊 ID |
| `patientName` / `departmentName` | 来自就诊病例的最小患者/科室信息（可选） |
| `clinicalRule` | `ruleCode/version/name/requiredFields/workflowSteps/promptFragment/enabled` |
| `medicalRecordContent` | 八字段草稿（`Map<String,String>`） |
| `contentFields` | 固定八字段顺序 |
| `missingFields` | 相对当前规则缺少的必填字段 |
| `prescriptions` | 本次就诊真实处方列表（用于治疗小结/用药医嘱） |
| `archivePreview` | `available/visitCaseId/recordConfirmed/recordId/recordNo/recordStatus/archiveStatus/archiveId/archiveNo/externalBlocking/warnings` |
| `degraded` | 是否降级 |
| `ragHit` / `toolWarnings` | RAG 命中与工具告警 |
| `pendingActionId/pendingActionType/pendingActionExpiresAt/pendingActionPayloadSummary` | 待办信息 |

### 5.2 `MEDICAL_RECORD_ARCHIVED` / `MEDICAL_RECORD_SAVED_PENDING_ARCHIVE` 的 `structuredData`

| 字段 | 说明 |
| --- | --- |
| `pendingActionId` / `actionType` | 已消费待办与类型 |
| `visitCaseId` / `patientId` / `doctorStaffId` | 服务端快照中的真实归属 |
| `status` | 下游返回状态：`ARCHIVED` 或 `SAVED_PENDING_ARCHIVE` |
| `archived` | 是否已归档 |
| `recordId` / `recordNo` | **真实病历 ID / 病历号** |
| `archiveId` / `archiveNo` | **真实归档 ID / 归档号**（已归档时） |
| `savedNow` | 本次是否新建/更新了病历（续接归档时为 `false`） |
| `blocking` / `warnings` | 阻塞项/告警项：`{severity,code,message}` |
| `clinicalRuleCode` / `clinicalRuleVersion` | 本次规则 |
| `content` | 最终八字段内容（合并医生调整后） |
| `followUpPendingActionId` | 阻塞时出现，指向 `ARCHIVE_EXISTING_RECORD` 续接待办 |
| `archiveRequiresFollowUp` | 是否需要继续归档 |

> 注意 `recordId` 是**下游病历 ID**，而响应顶层 `recordId` 是**AI 审计记录 ID**，两者不同。
> 演示/报告中的“病历号、归档号”取 `structuredData.recordNo/archiveNo`。

## 6. Tool Calling 工具 Schema 与 PII

| 工具 | 输入 Schema | 阶段 | 行为 |
| --- | --- | --- | --- |
| `resolveClinicalRule` | `{"type":"object","properties":{"ruleCode":{"type":"string","description":"诊疗规则编码，默认 OUTPATIENT_FIRST_VISIT"}}}` | A | 从 `ai_clinical_rule` 解析真实规则（版本/必填字段/流程），不存在 404、停用 409 |
| `getVisitClinicalBundle` | `{"type":"object","properties":{}}` | A | 读取真实门诊病历、诊断、医嘱、过敏/既往史、检查检验最终结果 |
| `getVisitPrescriptions` | `{"type":"object","properties":{}}` | A | 读取本次就诊真实处方，用于治疗小结与用药医嘱 |
| `previewArchiveReadiness` | `{"type":"object","properties":{}}` | A | 归档预检：病历是否确认、归档状态、外部阻塞项 |
| `saveAndArchiveMedicalRecord` | `{"type":"object","properties":{}}` | B | 入参忽略；使用服务端快照+医生调整内容调 `ai-save-and-archive`，幂等键 `agent:{pendingActionId}:emr` |

- 所有工具经 `AuditingToolCallback` 记录脱敏摘要；姓名/手机号/身份证 key 与文本正则均掩码，512 字符截断。
- 模型输入不包含 `patientId`、患者姓名、医生 ID；模型只能通过工具读取临床事实。
- `structuredData.patientName` 是页面展示必要的业务字段，演示截图时使用演示患者。

## 7. 错误码表

| HTTP | `code` | 触发场景 |
| --- | --- | --- |
| 400 | `VALIDATION_FAILED` | `visitCaseId` 缺失/非正；`ADMIN` 未传 `targetDoctorStaffId`；`clinicalRuleCode` 超长；`content.chiefComplaint` 超 2000；`Idempotency-Key` 缺失/超长 |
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
| 工具名 | `resolveClinicalRule/getVisitClinicalBundle/getVisitPrescriptions/previewArchiveReadiness/saveAndArchiveMedicalRecord` |
| 幂等派生键 | `agent:{pendingActionId}:emr` |
| 下游 | `AiMedicalRecordClient` → `/api/internal/medical-record/ai-save-and-archive` |
