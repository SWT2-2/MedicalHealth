# Iteration 03｜字段依据与病历质控

对应 [T10～T12](../planning/04_任务拆分文档.md)，承接[第二轮](iter02_规则选择与差异化核对.md)。

## 5.1 迭代计划

检查门诊、患者、医技和处方的资料来源。用受控样例覆盖无查体依据、未经复核报告、药物状态变化、数值单位冲突和否定反转。

## 5.2 架构设计

先从实际就诊资料构建可引用事实，再核对模型逐字段返回的候选文本。保留原始事实和能够验证的等价措辞，无法核对时回退到原文或空值并提示复核。在线和降级路径共享这一套检查，不追加模型调用。知识库仅作书写参考。

## 5.3 组件设计

- `MedicalRecordEvidenceService` 汇总初诊、正式诊断、已确认报告、医嘱与处方。沿用 `VisitClinicalBundleLoader`，避免改变 T4-2 的读取行为。
- `MedicalRecordQualityChecker` 核对数值、否定与有限的等价表述。`MedicalRecordWorkflowPlanner` 直接从已采纳的依据统计报告和处方。
- 面板逐字段展示依据、待核对原因及人工修改标记。正式病历回读和候选草稿分开显示。

## 5.4 数据与模型设计

`fieldEvidence` 是八字段对应的 `[{source,ref}]`；有单据号时引用对应报告或处方，病史等引用来源栏目。`qualityIssues` 每项含 `field/code/message`。处方限当前患者和就诊，只采纳 `CONFIRMED`、`PAID` 且有明细的记录；不从药品医嘱推断有效处方，不将支付解释为已服药。未确认报告不能用作检查结论。

## 5.5 接口与类设计

`MedicalRecordEvidenceService.evaluate(modelResult, clinical, prescriptions)` 返回 `Result(content, fieldEvidence, qualityIssues)`。`assist.structuredData` 增加相应字段。读工具轨迹只展示状态、耗时和通用摘要，避免将临床原文和提示模板复制到诊断面板。详见[接口文档](../../api/T4-3-medical-record-assistant-api.md)。

## 5.6 代码评审

评审 Astra 资料组件时发现原测试把缺少有效处方凭据的 `DRUG` 医嘱直接纳入用药摘要，已改为断言只使用真实有效的处方条目。修正流程计数与证据筛选口径不一致的问题。`MedicalRecordEvidenceServiceTest` 的三个合成样例通过，覆盖病史整理、否定反转、剂量单位变化、缺查体、报告复核与处方状态。没有开展临床准确率评估。

## 截至本轮的系统快照（跨 Session 交接）

- Java 17 资料与质控类位于 `backend-services/ai-service/.../ai/agent/`，Vue 展示位于 `frontend/src/components/ai/`。无新数据表或额外模型供应商。
- 已完成：逐字段来源、冲突回退和复核提示。局限：保守的文本比对可能拒绝合理改写，来源引用尚未提供原单据跳转。就诊时间、法定签名缺权威来源，标注待核实。
- 下一轮核对写入和续接的版本、只读状态查询以及超时处理，汇总工程验证证据。
