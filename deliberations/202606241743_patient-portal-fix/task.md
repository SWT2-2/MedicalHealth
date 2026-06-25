# 患者端修复任务

## 背景

位置：患者端。用户报告以下问题：

1. 提交智能分诊后无反应，无法给出分诊建议。
2. 一个人被允许反复挂号，可以无限制占用挂号余额。
3. 界面冗余信息太多，标题重复。大量开发阶段草稿内容直接写入前端。一些枚举类或者代码数据字段直接暴露在前端没有进行封装处理。
4. 挂号费显示为 UNPAID，疑似错误。检查检验意义不明。发票没有内容。
5. 科室和医生推荐功能未能与分诊建议连贯起来，且没有推荐的依据。
6. 候诊状态查看功能缺失。挂号缴费后没有下一步引导和路径。
7. 处方查看、取药状态查看和电子病历查看的功能无法使用，尚未明确是没有数据还是功能未实现。
8. AI 接入尚不明确。

## 已确认的关键根因

- `frontend/src/views/PatientPortal.vue` 中排班查询传参恒为 `undefined`，未与分诊结果联动。
- `frontend/src/stores/clinic.ts` 中 `runTriage` 直接把后端 `TriageResultResponse` 塞入前端 `TriageResult`，字段不匹配：后端返回 `sessionId/departmentId/departmentName/recommendedDoctors/reason/aiRecordId/ragHitSummary`，前端读取 `recordId/department/recommendedDoctor/ragHits`。
- 患者端初始化只加载患者资料；账单、药房、处方、病历等患者可读视图没有清晰接入或空态说明。
- 前端直接展示后端枚举，例如 `UNPAID`，缺少中文展示封装。
- 后端挂号创建会扣减号源和创建收费单，但缺少同一患者重复有效挂号限制。

## 实施目标

在新 worktree `/mnt/e/Dev/Projects/MedicalHealth/SWT2-2-MedicalHealth-patient-portal-fix` 中完成患者端模块修复，优先做到可用、可解释、可验证。

## 允许修改范围

- 前端患者端相关文件：
  - `frontend/src/views/PatientPortal.vue`
  - `frontend/src/stores/clinic.ts`
  - `frontend/src/stores/registrationQueue.ts`
  - `frontend/src/types.ts`
  - 必要时增加前端患者端辅助函数文件
- 后端挂号防重相关文件：
  - `backend-services/registration-service/src/main/java/com/neusoft/cloudclinic/registration/application/RegistrationApplicationService.java`
  - `backend-services/registration-service/src/main/java/com/neusoft/cloudclinic/registration/repository/RegistrationRepository.java`
  - 必要时增加对应测试

不要改动无关模块，不要回滚当前分支已有内容。

## 必做修复

1. 智能分诊结果正常展示：
   - 适配后端 `TriageResultResponse` 字段。
   - 展示推荐科室、推荐医生、建议原因、紧急程度、AI 调用状态或降级状态、RAG/依据摘要。

2. 分诊与排班联动：
   - 查询排班时按 `departmentId` 或推荐医生过滤/排序。
   - 推荐排班展示推荐依据，不只是展示 raw schedule。

3. 防重复挂号：
   - 后端创建挂号前限制同一患者对同一排班存在未取消/未完成挂号时重复创建。
   - 返回可读错误信息。

4. 患者端状态展示封装：
   - 不直接展示 `UNPAID/PAID/DISPENSED/ARCHIVED` 等枚举。
   - “挂号费”展示金额或“待支付/已支付”，不要把 `UNPAID` 当费用。
   - 检查检验、处方、取药、电子病历明确区分“暂无数据”“尚未开立/生成”“待支付/待执行/已完成”。

5. 缴费后路径：
   - 支付成功后刷新挂号/候诊信息或至少给出明确下一步：候诊、等待叫号、查看队列状态。
   - 如果当前后端没有患者可读队列接口，前端需给出真实限制说明，不能伪造数据。

6. 精简患者端界面：
   - 减少重复标题和开发阶段草稿式文案。
   - 页面流程应按患者视角组织。

## 验证要求

- 至少运行前端类型检查或构建相关命令。
- 如果修改后端，至少运行相关 Maven 测试或说明无法运行的原因。
- 输出文件需包含：
  - 变更摘要
  - 修改文件列表
  - 验证命令和结果
  - 剩余限制或后续建议
