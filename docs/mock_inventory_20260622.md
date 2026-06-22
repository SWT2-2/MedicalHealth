# Mock Inventory 2026-06-22

本清单记录当前代码中的 mock / 模拟边界。口径：生产运行路径不允许 AI、业务 API 或权限接口使用 mock；支付、发票和财务日结按需求边界允许模拟实现；单元测试里的 Mockito、MockMvc、测试专用适配器不属于生产运行 mock。

## 生产运行结论

- AI 生产 mock 已移除：`MockAiModelAdapter` 已删除，`cloudclinic.ai.mock.*` 配置已删除。
- 患者预问诊生产 mock 已移除：`MockDegradedPreConsultationAiClient` 已删除，预问诊只通过 `RestPreConsultationAiClient` 调用 `ai-service`。
- `forceDegraded` API 入参和跨服务传递已移除，前端和验收脚本不能再强制 AI 降级。
- `AiCallMode.MOCK` 已从生产枚举删除；旧库中的 `MOCK` 记录通过迁移更新为 `SPRING_AI`。
- RAG 初始化数据使用本地确定性向量索引，provider 标记为 `LOCAL_DETERMINISTIC`，用于真实知识库检索链路的初始索引，不是前端假数据。

## 仍然允许的模拟点

| 类别 | 文件/位置 | 说明 |
|---|---|---|
| 模拟支付 | `billing-service` 支付接口、验收脚本中的 `paymentMethod:"MOCK"`、前端 `SIMULATED_*` 支付方式 | 需求明确真实支付不在范围内；模拟支付会真实落库、发布事件并驱动医技、处置、药房、病历状态。 |
| 模拟发票/财务 | `billing-service` 发票和日结接口、`frontend/src/stores/billingPayment.ts` | 发票号、补打、日结为系统内简化实现，不对接真实税控或财务系统。 |
| 医疗设备/PACS/LIS 样例资源 | 需求文档、医技影像分析 seed | 不对接真实设备；任务、报告、复核、overlay 和归档记录均走真实数据库表。 |

## 测试替身

以下属于测试层 mock/stub，不进入生产包运行：

- 后端 `src/test` 中的 Mockito、Spring `MockMvc`、`MockHttpServletRequest/Response`。
- `AiServiceApplicationTest.TestAiConfig` 中的测试专用 `AiModelAdapter`，仅在 Spring Boot 测试上下文中注入。
- 前端 e2e 视觉测试中的 `page.route` API stub，用于视觉回归，不作为业务验收通过证据。

## 历史迁移与文档残留

- 旧迁移文件名仍包含 `seed_demo`，这是历史 Flyway 文件名，不能改名以免破坏已部署库的 checksum。
- 新增迁移已将旧 seed 中的“演示/mock/降级”运行数据修正为真实初始数据或 `SPRING_AI` 成功记录。
- `docs/1_requirements.md` 和设计文档中“示例影像/示例数据”是教学项目允许的初始资源表述，不代表运行时代码 mock。

## 当前扫描口径

生产代码中保留的 `MOCK` 主要是支付方式和旧数据迁移条件；`mock` 关键字大量出现在测试包、历史需求文档或测试框架类型名中。后续新增业务功能时，除支付/发票/财务简化外，应继续接真实后端接口和持久化表，不得用前端假数据或生产 mock 适配器掩盖未实现功能。
