# 鸿蒙开发技术覆盖说明

本说明用于核对 CloudClinicHarmonyModule 与课程中 HarmonyOS 相关知识点的对应关系。

| 课程知识点 | 本模块覆盖方式 | 对应材料 |
|---|---|---|
| HarmonyOS 应用 | 建立 Stage 模型应用模块，支持 phone/tablet 设备类型 | `module.json5`、`EntryAbility.ets` |
| ArkTS | 使用严格类型定义 `PatientProfile`、`TriageResult`、`ScheduleOption`、`QueueSnapshot`、`RegistrationContext`、`RegistrationStep`、`RegistrationCardSummary` | `CloudClinicModel.ets` |
| ArkUI | 使用 `Navigation`、`Column`、`Row`、`List`、`TextInput`、`TextArea`、`Button`、`ForEach` | `pages/*.ets` |
| 核心业务模块鸿蒙化 | 统一选取 MedicalHealth 患者挂号模块，包括患者登录、挂号前预问诊、号源选择、提交挂号、挂号费支付、支付状态回写和候诊提醒 | `PatientLogin.ets`、`Index.ets`、`TriageConsult.ets`、`VisitTimeline.ets` |
| 一次开发，多端部署 | 工程声明支持 phone/tablet；新增手机单列和平板分栏适配预览 | `module.json5`、`MultiDevicePreview.ets` |
| 元服务思路 | 将挂号前预问诊、号源确认、挂号费提醒和候诊查看设计为可拆分的轻量入口 | 报告“万能卡片与元服务扩展” |
| 万能卡片 | 提供 FormExtensionAbility、卡片页面和 `form_config.json` | `ClinicCardFormAbility.ets`、`ClinicCardWidget.ets`、`form_config.json` |
| 与原系统衔接 | 通过 `/api/patient/login`、`/api/triage/consult`、`/api/catalog/schedules/available`、`/api/registrations`、`/api/billing/charge-bills/{id}/pay`、`/api/registrations/queue` 等接口复用 MedicalHealth 后端 | `CloudClinicApi.ets`、README 接口映射 |
| 原生智能 | 复用 MedicalHealth 的 AI 分诊、Prompt、RAG 和流式能力，为挂号推荐科室、医生和号源，不在鸿蒙端直接生成医疗结论 | `TriageConsult.ets`、报告 AI 说明 |
| 工程可展示性 | 提供 README、截图指南、覆盖说明、高保真报告图和可操作页面状态流转 | `README.md`、`SCREENSHOT_GUIDE.md`、报告脚本 |

## 进一步完善方向

- 在 DevEco Studio 中截取真实 Previewer 或模拟器画面并替换报告中的部分高保真说明图。
- 在 `CloudClinicApi.ets` 中补充实际 HTTP 请求实现，将演示数据替换为网关返回数据。
- 增加平板端分栏页面，进一步体现多端部署适配。
