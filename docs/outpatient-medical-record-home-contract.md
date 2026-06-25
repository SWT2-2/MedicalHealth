# 门诊病例首页聚合接口契约

## 接口

- Method: `GET`
- Path: `/api/outpatient/visit-cases/{visitCaseId}/medical-record-home`
- Auth: 当前登录用户必须具备该就诊的读取权限。医生仅能读取自己 doctorProfileId 关联的就诊。

## 返回模型

```json
{
  "visitCase": {},
  "patientSummary": {},
  "initialConsultation": null,
  "diagnoses": [],
  "medicalOrders": [],
  "aiSuggestions": [],
  "workflowStatus": {}
}
```

## 字段约定

- `visitCase`: 复用 `VisitCaseResponse`，包含就诊号、挂号 ID、患者 ID、科室、医生、就诊日期、挂号收费单 ID 和就诊状态。
- `patientSummary`: 复用 `PatientSummaryResponse`，当前最小字段为 `patientId`、`patientName`。
- `initialConsultation`: 复用 `InitialConsultationResponse`；未保存初诊时返回 `null`，不返回静态默认文案。
- `diagnoses`: 复用 `DiagnosisResponse`，按 ID 升序返回。
- `medicalOrders`: 复用 `MedicalOrderResponse`，按 ID 升序返回。
- `aiSuggestions`: 复用 `AiSuggestionDraftResponse`，按 ID 倒序返回，第一条为最新建议。
- `workflowStatus`: 页面级状态聚合，不要求前端再拼散接口。

## workflowStatus

```json
{
  "hasInitialConsultation": true,
  "hasDiagnosis": true,
  "hasMedicalOrder": true,
  "archived": false,
  "registrationFeeLinked": true,
  "orderChargeLinked": true,
  "registrationChargeBillId": 800,
  "pendingChargeLinkCount": 0
}
```

- `archived`: 当前由 `VisitCaseStatus.COMPLETED` 推导。
- `registrationFeeLinked`: `visitCase.chargeBillId != null`。
- `orderChargeLinked`: 已有医嘱且所有医嘱都有 `chargeBillId`。
- `pendingChargeLinkCount`: 未关联收费单的医嘱数量。

## 保存后回显

- 初诊保存：`PUT /api/outpatient/visit-cases/{visitCaseId}/initial-consultation`
- 诊断保存：`POST /api/outpatient/visit-cases/{visitCaseId}/diagnoses`
- AI 建议：`POST /api/outpatient/visit-cases/{visitCaseId}/ai-suggestions`
- 医嘱确认：`POST /api/outpatient/visit-cases/{visitCaseId}/medical-orders/confirm`

以上接口成功后，调用病例首页聚合接口必须能立即读到最新数据。
