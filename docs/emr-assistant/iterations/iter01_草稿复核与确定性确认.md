# Iteration 01｜草稿复核与确定性确认

基线 `f8a0ba4d`。本次在同一工作区连续实施四轮，按功能记录设计和评审；各轮共享最终集成验证结果。本文对应[工单 T01～T06](../planning/04_任务拆分文档.md)。

## 5.1 迭代计划

先修复八字段草稿和阻断提示的接口错配，再确认医生能修改、清除和回读正式正文。保留主表单独立书写入口。T01 建测试环境，T02～T03 处理展示和就诊切换，T04 打通清除、直接执行工具与版本传递，T05 核对旧草稿，T06 做集成检查。

## 5.2 架构设计

生成阶段仍由 Spring AI 读取临床资料。确认阶段只执行一个已授权动作，服务端校验待办归属、令牌和内容，再领取执行租约，按待办派生幂等键并调用受审计的 `saveAndArchiveMedicalRecord`。此阶段不再读取活动提示模板或访问模型。`DIRECT_TOOL` 审计保留工具轨迹，运营统计排除该类记录。

## 5.3 组件设计

| 组件 | 责任 |
| --- | --- |
| `MedicalRecordAgentPanel.vue`、`medicalRecordResponse.ts` | 解析 `medicalRecordContent` 与 `archivePreview`，允许空项补录；状态判定与差异计算独立测试 |
| `MedicalRecordReviewDialog.vue` | 分列主表单、助手草稿和最终正文。保存时有冲突的人工内容需明确选择；回填默认保留已有值 |
| `DoctorRecord.vue`、`workflow.ts` | 保护手工路径、切换就诊清理状态、忽略迟到响应；回读正式病历时保留真实空值 |
| `MedicalRecordAgentService`、`AiPendingActionService` | 校验和领取待办，锁定操作参数、直接执行工具、记录成功或失败 |

## 5.4 数据与模型设计

`content` 省略项、`null` 和旧客户端空白字符串保留快照；`clearFields` 明确清除，和非空修订冲突时拒绝。主诉、诊断必须有值。服务端八字段允许空值，页面编辑时映射为空字符串。共享 Jackson 配置会省略空值，助手返回正文时使用显式 JSON null，避免把合法空草稿误判为异常结构。未改表。

## 5.5 接口与类设计

- `MedicalRecordConfirmRequest(pendingActionId, confirmationToken, content, clearFields)`：校验失败返回 400，待办仍可更正。续接只传前两项。
- `reviewedContent` 合并修订，`executeSaveAndArchive` 直接调用工具。`AiMedicalRecordClient` 与病历服务内部 DTO 同步传递操作、病历 ID 和版本。
- 原有 `MEDICAL_RECORD_DRAFT` 降级读取兼容 `doctorProvidedContent`，保留原来顶层字段和 `doctorProvidedContext` 优先顺序。

## 5.6 代码评审

核对 Astra 前端和病历服务实现时，发现正式病历已清除的字段可能被初诊数据补回，改为只显示正式回读值。补上诊断 512 字符限制，避免写入时才遇到数据库列长度错误。前后端测试覆盖差异选择、清除摘要、必填项保护、无效编辑后再提交、确认时无模型交互、旧草稿字段兼容和切换就诊。测试数量统一见第四轮，不重复计数。

## 截至本轮的系统快照（跨 Session 交接）

- Vue 3、TypeScript、Vitest、Vue Test Utils、happy-dom；Java 17、Spring AI、JPA。入口：`frontend/src/components/ai/`、`backend-services/ai-service/` 和 `backend-services/medical-record-service/`。
- 已完成：两阶段确认、草稿复核及定向测试。待验证：两条入口在真实工作站同时操作、已保存病历的跨服务回读。
- 下一轮使用规则服务已有定义，把医生的书写重点转成具体核对项。实际部署需先更新病历服务，再更新 AI 服务和前端。
