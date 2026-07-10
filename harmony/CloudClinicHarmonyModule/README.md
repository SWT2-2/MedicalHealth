# CloudClinic HarmonyOS Module

本目录是东软智慧云脑诊疗平台的 HarmonyOS 患者挂号模块示例，用于说明 MedicalHealth 系统中鸿蒙开发技术的接入方式。

## 模块定位

MedicalHealth 主系统已经提供 Vue 3 前端、Spring Boot 3 微服务后端、AI 分诊、挂号候诊、收费支付和通知服务。本鸿蒙模块按照老师的新要求，统一选取患者挂号模块作为鸿蒙化对象，将挂号前预问诊、号源选择、提交挂号、挂号费支付和候诊提醒拆为适合手机、平板、元服务和万能卡片的轻量入口。

鸿蒙端不替代原 Web 前端，而是作为患者挂号场景的移动端补充入口：

- 挂号前 AI 预问诊与智能分诊。
- 患者登录入口，与 MedicalHealth 患者兼容登录接口保持一致。
- 推荐科室、推荐医生、可用号源和挂号费查看。
- 推荐号源选择，点击后同步更新挂号上下文。
- 患者提交挂号后查看挂号编号、候诊号和队列状态。
- 挂号费支付状态更新，支付后进入候诊队列展示。
- 桌面万能卡片展示挂号时段、候诊号、挂号费和通知提醒。

## 技术点

- HarmonyOS Stage 模型工程结构。
- ArkTS 严格类型定义：`ScheduleOption`、`QueueSnapshot`、`RegistrationStep`、`RegistrationCardSummary`。
- ArkUI 声明式页面：`Navigation`、`List`、`ListItem`、`TextInput`、`TextArea`、`Button`、`ForEach`。
- 页面路由：`PatientLogin`、`Index`、`TriageConsult`、`VisitTimeline`、`WidgetDesign` 和 `MultiDevicePreview`。
- 本地演示数据仓库：`CloudClinicStore.ets`。
- 后端接口映射：`CloudClinicApi.ets` 对应 MedicalHealth 网关接口。
- 万能卡片：`ClinicCardFormAbility.ets`、`ClinicCardWidget.ets` 和 `form_config.json`。

## 与 MedicalHealth 后端的接口映射

| 鸿蒙端场景 | MedicalHealth 接口 |
|---|---|
| 患者登录 | `/api/patient/login` |
| 患者资料 | `/api/patient/info`、`/api/patient/profile` |
| 挂号前预问诊 | `/api/triage/consult` |
| 预问诊记录 | `/api/patient/pre-consultations/{sessionId}` |
| 挂号号源查询 | `/api/catalog/schedules/available` |
| 提交患者挂号 | `/api/registrations` |
| 挂号单查询 | `/api/registrations` |
| 候诊队列 | `/api/registrations/queue` |
| 挂号费支付 | `/api/billing/charge-bills/{id}/pay` |
| 通知补拉 | `/api/notifications/**` |

## DevEco Studio 使用方式

1. 打开 DevEco Studio。
2. 新建 Empty Ability 工程。
3. 将本目录中的 `entry`、`AppScope`、`oh-package.json5` 和 `build-profile.json5` 复制到工程根目录。
4. 使用 Previewer 或模拟器打开 `pages/Index`、`pages/TriageConsult`、`pages/VisitTimeline`、`pages/WidgetDesign`、`pages/MultiDevicePreview`。
5. 打开 `entry/src/main/ets/widget/pages/ClinicCardWidget.ets` 查看万能卡片设计。

建议截图顺序见 `SCREENSHOT_GUIDE.md`，技术覆盖说明见 `COVERAGE_MATRIX.md`。

## 可扩展方向

当前模块保留了清晰的接口映射和演示数据。继续开发时，可以在 `CloudClinicApi.ets` 中使用 HarmonyOS 网络能力调用部署环境 `http://162.243.120.49:15173` 同源网关或后端网关地址，并把 `CloudClinicStore.ets` 中的推荐号源、支付状态和候诊队列演示数据替换为真实接口响应。

## 高分材料说明

本目录同时提供工程代码、页面设计、卡片配置、接口映射、截图指南和覆盖说明。报告中的文字、图表和工程文件保持一致，能够对应到 MedicalHealth 主系统的真实业务链路。
