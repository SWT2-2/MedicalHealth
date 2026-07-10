# CloudClinic HarmonyOS 截图指南

本指南用于在 DevEco Studio 中补充真实运行截图。报告已经提供高保真说明图，若需要进一步提高可信度，可以按以下顺序截取 Previewer、模拟器或真机页面。

## 建议截图清单

1. DevEco Studio 工程结构：展示 `AppScope`、`entry`、`ets/pages`、`ets/common`、`ets/formability` 和 `resources/base/profile`。
2. `module.json5` 配置：展示 `EntryAbility`、`extensionAbilities` 和 `$profile:form_config`。
3. `PatientLogin.ets` 预览：展示患者手机号、密码和 `/api/patient/login` 接口映射。
4. `Index.ets` 预览：展示患者挂号工作台、候诊号、挂号前分诊摘要和挂号流程。
5. `Index.ets` 交互状态：展示推荐号源卡片和点击号源后同步更新的挂号上下文。
6. `TriageConsult.ets` 预览：展示症状输入、信息完整度、挂号建议、推荐号源和 `/api/triage/consult`。
7. `VisitTimeline.ets` 预览：展示预问诊、号源选择、提交挂号、挂号费支付和候诊提醒。
8. `VisitTimeline.ets` 支付状态：点击“模拟支付挂号费”后展示已支付状态和候诊队列。
9. `MultiDevicePreview.ets` 预览：展示手机单列和平板分栏适配设计。
10. `WidgetDesign.ets` 或 `ClinicCardWidget.ets` 预览：展示挂号万能卡片效果。

## 截图命名建议

```text
fig01_deveco_project_structure.png
fig02_module_form_config.png
fig03_patient_login_preview.png
fig04_registration_home_preview.png
fig05_registration_schedule_selected.png
fig06_registration_triage_preview.png
fig07_registration_timeline_preview.png
fig08_registration_payment_done.png
fig09_multidevice_preview.png
fig10_registration_card_preview.png
```

## 截图注意事项

- 截图尽量显示 DevEco Studio 左侧工程目录和右侧预览画面。
- 不要使用低保真原型图替代运行界面。
- 若只使用 Previewer，也应让页面标题、核心控件和对应 `.ets` 文件名同时可见。
- 万能卡片截图优先展示真实卡片预览，其次展示 `WidgetDesign.ets` 页面预览。
