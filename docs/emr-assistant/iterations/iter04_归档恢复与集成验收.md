# Iteration 04｜归档恢复与集成验收

**交接状态：四轮核心代码已落地，定向测试与前端生产构建通过。真实网关、MySQL 并发、在线模型及浏览器联调待验证。** 本次基线 `f8a0ba4d`，同一工作区内完成，未按轮次拆分 Git 提交。

相关材料：[改动方案](../病历助手改动方案.md) · [任务及验收用例](../planning/04_任务拆分文档.md) · [接口契约](../../api/T4-3-medical-record-assistant-api.md) · [第一轮](iter01_草稿复核与确定性确认.md) · [第二轮](iter02_规则选择与差异化核对.md) · [第三轮](iter03_字段依据与病历质控.md)

## 5.1 迭代计划

- T13：验证首次创建、其他入口抢先保存、已有记录的版本核对、阻断续接和重复请求。
- T14：确认响应丢失时只读核实结果；已归档时保持终态，区分写入与通知结果。
- T15：同步接口、冒烟与端到端脚本，汇总已执行和待执行的验收项。

## 5.2 架构设计

`ai-service` 负责待办和工具审计；`medical-record-service` 负责正式病历、材料检查及归档事务。新协议按 `agent:{pendingActionId}:emr` 对整个写操作做幂等控制，重试先回放同一请求的结果。新待办续接使用新的键，必须指向同一正式记录及相同版本。

`doCheckArchive` 会写入 `CHECKED`，首次检查时可提前分配归档号。页面只读回查走独立 GET，结合正式病历列表核对 ID、版本、状态和编号。结果未知时保留提示，不自动补发 POST。已归档时检查和归档都提前返回。归档事务先刷新 JPA 变更以发现乐观锁冲突，再发布事件及同步通知；跨服务调用仍可能出现结果延迟。

## 5.3 组件设计

| 文件 | 评审重点 |
| --- | --- |
| [MedicalRecordAgentService.java](../../../backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/agent/MedicalRecordAgentService.java) | `reviewedContent` 在领取前校验；`executeSaveAndArchive` 直接执行一次受审计回调，续接不发正文 |
| [MedicalRecordApplicationService.java](../../../backend-services/medical-record-service/src/main/java/com/neusoft/cloudclinic/medicalrecord/application/MedicalRecordApplicationService.java) | `saveAndArchiveForAi` 做幂等与归属校验，`doSaveAndArchiveForAi` 处理版本及状态，`readArchiveReadiness` 仅读取 |
| [MedicalRecordAgentPanel.vue](../../../frontend/src/components/ai/MedicalRecordAgentPanel.vue) | `readBack` 将正式病历与预期版本、确认正文比对；不一致时暂停原待办 |
| [DoctorRecord.vue](../../../frontend/src/components/workspaces/DoctorRecord.vue)、[workflow.ts](../../../frontend/src/stores/workflow.ts) | `refreshRecord`、`readMedicalRecord` 同步同一就诊下的病历、归档和门诊首页 |

## 5.4 数据与模型设计

| 场景 | 输入和结果 |
| --- | --- |
| 首次创建 | `CREATE_AND_ARCHIVE` 携带医生确认正文；已有正式记录且非原请求重放，返回冲突 |
| 受阻 | `SAVED_PENDING_ARCHIVE` 返回 `recordId/recordNo/recordVersion`、`blocking` 和 `ARCHIVE_EXISTING_RECORD` 待办 |
| 续接 | `ARCHIVE_EXISTING` 只发预期 ID、版本及就诊和操作者；0 是有效版本，缺失或变化返回 409 |
| 完成 | `ARCHIVED` 与病历号、归档号均核实后锁定页面；续接 `savedNow=false` |

复用正式病历 `@Version` 及两张表的就诊唯一约束，没有数据库迁移。未指定 `operation` 的旧内部调用保留原行为。运营统计排除 `DIRECT_TOOL`，历史记录保留原模式。

## 5.5 接口与类设计

- `GET /api/medical-records/visit-cases/{visitCaseId}/archive-status`：只读，返回 `ArchiveReadinessPreviewResponse`。`GET /api/medical-records?visitCaseId=…` 返回正式正文和版本。
- `AiSaveAndArchiveRequest` 新增 `operation/expectedRecordId/expectedVersion`；`AiSaveAndArchiveResponse` 和预检响应新增 `Long recordVersion`，与 `AiMedicalRecordClient` 镜像类型一致。
- 两个公共 POST 路径不变，生成阶段新增规则复核分支和依据字段，确认支持 `clearFields`。审计 ID 取顶层 `recordId`，正式病历 ID 取 `structuredData.recordId`。

## 5.6 代码评审与验证

复查 Astra 实现时重点处理了三处衔接：下游版本冲突需保留 HTTP 409；前端回读要同时核对病历状态和归档状态；确认超时后人工回查明确无正式记录时，允许重新生成，不复用结果不明的旧待办。接口示例及验证脚本已同步。

### 验证环境与命令

Windows、Microsoft OpenJDK 17.0.21.1、Maven 3.9.16、Node.js 24.13.0。系统默认 JDK 21 不符合仓库版本约束，最终验证使用临时目录中校验过 SHA-256 的 JDK 17 和本机 Maven 缓存，未改全局 Java 配置或仓库 Enforcer 要求。以下为在仓库根目录、工具已加入 PATH 时的等价命令：

```powershell
mvn -f backend-services/pom.xml -pl ai-service,medical-record-service -am '-Dtest=MedicalRecordAgentServiceTest,MedicalRecordEvidenceServiceTest,AiApplicationServiceScenarioAccessTest,AiOpsDashboardControllerTest,AiAgentControllerContractTest,AiDownstreamClientHeaderPropagationTest,MedicalRecordApplicationServiceAiTest,MedicalRecordApplicationServiceArchiveTest,InternalMedicalRecordControllerAiContractTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
npm --prefix frontend ci --no-fund --no-audit
npm --prefix frontend test
npm --prefix frontend run build
node --check scripts/e2e-business-verify.mjs
bash scripts/smoke-swt3-agents.sh --dry-run
```

| 检查 | 结果与边界 |
| --- | --- |
| AI 服务 | 6 个测试类，40 项通过。Agent 使用 H2 和模拟模型、下游客户端。调整生成提示后重新运行 Agent 5 项，未重复计数 |
| 病历服务 | 3 个测试类，33 项通过。覆盖内部 DTO、只读接口、幂等、版本 0 与过时版本；并发冲突为模拟场景 |
| 前端 | 两个文件、7 项通过，使用 happy-dom 和模拟 API。`vue-tsc` 与 Vite 生产构建通过；第三方注释和大包体积警告仍在 |
| 脚本 | Node 与 Bash 语法检查通过，冒烟 `--dry-run` 仅打印计划。未发送真实业务请求 |

### 验收用例覆盖情况

| 用例 | 已验证 | 仍需核实 |
| --- | --- | --- |
| V01 | 部分、全空和缺失正文，八项编辑与阻止异常提交 | 真实页面渲染 |
| V02 | 人工选版、删除摘要、误删诊断后保留待办 | MySQL 写入后原始内容比对 |
| V03 | 阻断后续接，版本 0、缺版本和版本变化 | 外部条件反复变化及再次阻断 |
| V04 | 响应缺编号、模拟超时后回查已归档或未知 | 实际网络中断和延迟恢复 |
| V05 | 切换就诊丢弃迟到草稿、其他医生被拒 | 在线切换角色与管理员目标不符 |
| V06 | 三规则差异、工具参数覆盖无效、规则冲突停在复核 | 真实规则库停用和恢复 |
| V07 | 模型离线仍生成确定性草稿，未接入历史资料时明确提示 | 处方与预检服务分别中断 |
| V08 | 否定、缺查体、数值单位、处方状态和未确认报告样例 | 临床人员核对实际样本 |
| V09 | 旧草稿降级字段、其他入口抢先保存冲突 | 医生手工路径和助手并行操作，签名及就诊时间来源 |
| V10 | 确认与续接不请求模型，旧动作、重放与重复事件保护 | 真实并发事务及租约到期恢复 |
| V11 | 工具轨迹、两类 ID、直接执行不计模型调用 | 在线审计材料与患者端回读 |

Q01 一致性有定向覆盖，待真实并发验证；Q02 仅固定样例通过，不推断临床准确率；Q03 编译和组件测试通过，待真实手工路径联调；Q04 有工具状态、模式与回读提示，未测在线 P95、超时率或节省时间。

## 截至本轮的系统快照（跨 Session 交接）

- **技术栈及目录**：Vue 3、TypeScript、Vitest，`frontend/src/components/ai/` 与 `components/workspaces/DoctorRecord.vue`；Spring AI 1.1.8 和 Java 17，`backend-services/ai-service`、`medical-record-service`；接口在 `docs/api/`，验证脚本在 `scripts/`。
- **代码已完成**：八字段复核与清除、规则建议和步骤、来源及冲突提示、确定性确认、带版本续接、归档只读回查。首轮到第四轮共 80 项定向测试通过。未执行 Git 提交或推送。
- **限制**：意图匹配依赖关键词，历史报告自动比较未接入；语义检查相对保守，可能拒绝正确的改写。签名与真实就诊时间待核验。模型离线时可继续确认已签发待办，重新生成仍依赖规则、临床数据和提示模板。患者端原有访问策略未改。
- **下轮起点**：Docker 守护进程当前不可用，在线冒烟还需要 `jq`。在独立演示环境先部署病历服务，再部署 AI 服务和前端；用一份已有主诉和诊断、无正式病历的模拟就诊验证首次归档，另用有未完成检查的就诊验证续接。核对病历号、归档号、患者端和事件数。脚本实际运行会创建不可通过公开接口删除的归档记录。
