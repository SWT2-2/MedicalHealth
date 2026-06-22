# 需求差距审计与本轮收敛记录

- 审计日期：2026-06-22
- 对照文档：`docs/1_requirements.md`
- 审计口径：按“接近真实门诊医疗管理系统”核验，不接受只有静态演示页；支付、发票、财务按需求边界采用模拟实现。

## 结论

项目后端已经具备较完整的微服务边界：认证、目录、患者、挂号、收费、门诊、医技、处置、处方、药房、病历、AI、通知、运维和网关均有服务与 API。主要缺口集中在前端：若只看原页面，部分岗位只有状态展示或 disabled 按钮，患者注册/真实挂号、医生最终确认、收费开票日结、药房退药、管理端基础资料和 RAG/排班维护入口不足。

本轮已经把这些缺口收敛为可操作入口，并修正若干前端请求体与后端 DTO 不一致的问题。

## 已补齐缺口

| 缺口 | 本轮实现 |
|---|---|
| 患者只能登录/分诊，缺新患者建档 | 登录页新增新患者建档表单，调用 `/api/patient/register`。 |
| 患者端缺真实挂号创建 | 患者门户新增排班查询、排班选择、挂号创建，调用 `/api/catalog/schedules/available` 和 `/api/registrations`。 |
| 患者端缴费按钮不驱动状态 | 缴费按钮接入 `/api/billing/charge-bills/{id}/pay`。 |
| 医生初诊请求体与后端不一致 | `clinic` store 改为提交 `chiefComplaint/presentIllness/physicalExam`。 |
| 医生端缺诊断确认入口 | 医生页新增诊断保存，调用 `/api/outpatient/visit-cases/{id}/diagnoses`。 |
| 医嘱确认包裹格式不匹配 | 改为按后端 `ConfirmMedicalOrderRequest` 直接提交单个医嘱。 |
| 医生端缺处方创建、确认闭环 | 新增处方草稿、AI 审核、医生确认入口，调用 `/api/prescriptions`、`/api/prescriptions/{id}/ai-review`、`/api/prescriptions/{id}/confirm`。 |
| 医生端缺 AI 病历生成和正式保存入口 | 新增 AI 生成病历、保存正式病历入口，调用 `/api/medical-record/generate`、`/api/medical-record/save`。 |
| 医技端缺任务接收、采样、AI 初报、影像分析操作 | 医技页新增接收、采样、AI 初报、影像 AI、最终结果确认入口。 |
| 处置端缺接收和执行记录入口 | 处置页新增接收、开始、保存执行记录、完成处置入口。 |
| 药房端缺配药、退药和药库维护 | 药房页新增配药、发药、申请退药、完成退药、药库维护入口。 |
| 收费员端缺开票、补打、退费、日结闭环 | 收费页新增模拟收费、开票、补打、退费申请/驳回、日结创建/确认/导出。 |
| 管理端缺基础资料和 AI 运营维护入口 | 管理页新增科室、药品、项目维护、知识库导入、向量化任务、RAG 检索、AI 排班生成/冲突检查/应用。 |
| 前端状态管理与需求列项不匹配 | 新增 `registrationQueue`、`visitEncounter`、`billingPayment`、`pharmacy`、`medicalExecution`、`adminOps` 领域 store。 |
| Vitest 误收 Playwright E2E | 新增 `vitest.config.ts`，`npm test` 明确只跑 `src/**/*.test/spec.ts`，E2E 仍由 Playwright 单独执行。 |

## 范围边界仍按模拟实现

以下能力按 `docs/1_requirements.md` 的范围边界处理，不做真实外部系统接入：

- 真实支付接口：保留模拟支付状态流转。
- 真实发票系统：保留模拟发票号、补打/重打和日结记录。
- 真实财务系统：保留门诊收费日结和导出状态，不实现复杂财务凭证。
- 真实 PACS/LIS/医疗设备：医技结果、影像 AI 使用系统内任务和示例/降级 AI 结果。
- 真实医保、电子签名、医疗合规审计：文档中已明确不纳入核心范围。

## 本轮验证

- `npm test -- --run`：通过。当前没有 Vitest 单元用例，配置为 `passWithNoTests`，且不再误收 Playwright 用例。
- `npm run build`：通过。
- 构建仍有两个非致命警告：
  - `@vueuse/core` 中 PURE 注释位置警告，来自第三方包。
  - 部分 chunk 超过 500 kB，属于现有打包体积提示，不影响运行。

## 后续建议

后端主服务已有真实 API 和分阶段验收材料。本轮前端已经补齐关键操作入口；下一步若要进一步接近“真实医疗系统”，建议增加针对新增 store 的 Vitest 单元测试和 Playwright 全流程用例，覆盖患者建档、挂号、收费、医生接诊、医嘱、医技/处置、处方、药房、病历归档、管理端 RAG 与 AI 排班。
