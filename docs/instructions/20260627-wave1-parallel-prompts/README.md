# Wave 1 Parallel Development Prompts

本文件夹保存第一批大范围并行开发的分发 prompt。主 Agent 负责调度、同步基线、收敛验证和合并建议；子 Agent 各自负责一个角色或横切模块的闭环。

## 文件列表

- `00-main-agent-dispatch.md`：主 Agent 调度、验收和收尾 prompt。
- `01-patient-registration.md`：患者端、预问诊、排班推荐、挂号和候诊入口。
- `02-billing-cashier.md`：收费员、支付状态、退费、发票和日结。
- `03-doctor-outpatient-prescription.md`：门诊医生、病历首页、医嘱、结果查看和处方。
- `04-execution-medical-tech-treatment.md`：检查、检验、处置执行端。
- `05-medical-record-archive-notification.md`：病案归档、电子病历、通知和患者可见读模型。
- `06-harness-coverage-extension.md`：harness 覆盖扩展和跨模块 anti-fake 质量门。

## 使用原则

- 所有子任务必须以最新 `origin/meilingluo-fix` 为基线创建独立 worktree。
- 每个子任务开始前必须按项目规范写或更新自己的 `docs/instructions` 执行记录。
- 子 Agent 可以自主选择具体实现方式，但必须以真实业务闭环和可验证证据作为完成标准。
- 不允许用静态 mock、局部状态或单纯成功提示替代后端事实。
- 未经用户确认，不合并回 `meilingluo-fix`，不推送 `main`。
