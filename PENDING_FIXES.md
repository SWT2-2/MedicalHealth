# 未闭环缺陷清单（PENDING_FIXES）

> 基线：`07afe66`（在 `07ad8a5` 基础上已完成 Redis 7、SWT3 AI Agents、4 项技术栈升级与全链路真环境 E2E 反“假绿”修复）
> 来源：[code_review_audit_report.md](code_review_audit_report.md)，共 84 项
> 当前覆盖：**已修 50 / 部分修复 17 / 完全未修 17** —— 本清单记录历史审计中「部分修复 + 完全未修」共 **34 项**（其中真环境全栈联调新发现的 7 处 P0/P1“假绿”缺陷均已闭环，见 [FIXES_APPLIED.md](FIXES_APPLIED.md) 第十五节）
> 判定方式：逐项静态对照源码与单测/构建/全栈真环境 E2E 验证；已修项见 [FIXES_APPLIED.md](FIXES_APPLIED.md) 第十二至十五节

## 一、P0 剩余（1 项，为「部分修复」，无完全未修）

| ID | 现状（已修 / 未修） | 建议下一步 |
| --- | --- | --- |
| P0-09 | Outbox 派发已改 `afterCommit`；**远端 HTTP 写调用仍在未提交事务内**（挂号→收费/患者、处方→药房、药房→收费等） | 改为 Outbox/补偿驱动，把远端调用移出事务 |

## 二、P1 完全未修（7 项）

| ID | 问题 | 建议下一步 |
| --- | --- | --- |
| P1-05 | 种子迁移 `staff_id` 重复（1 与 121），`V1_11_0` 更新不存在的用户名 `doctor_resp_linyuchen`（报告部分过时：`findByStaffId` 已无调用方） | 清理重复种子、修正用户名，补唯一约束前先审计 |
| P1-09 | 患者可遍历员工手机号/工号与医生私有处方模板（`StaffController`、`CatalogItemController` 无角色/归属校验） | 加角色校验 + 手机号脱敏 |
| P1-11 | AI 排班 `requireAdmin` 写在幂等 Lambda 内，重放可绕过；`createScheduleSuggestion` 忽略 AI 结果固定早/晚班 | 鉴权移出 Lambda，真正使用 AI 返回 |
| P1-14 | `outbox_delivery` 旧 `NOT NULL` 列（`consumer`/`status`）未清理；当前无 JPA 插入路径，属潜伏 | 迁移中 DROP 旧列或补列映射 |
| P1-17 | 医技 `extraInput.putAll()` 在服务端上下文之后执行，可覆盖 `patientId/taskId/itemName`（Prompt 注入） | 客户端输入先放、服务端权威字段后放或直接拒绝保留键 |
| P1-19 | 生产退费审批仍暴露 `simulateFailure: true`；患者账单查询静默丢弃全部筛选参数 | `simulateFailure` 仅 dev profile；筛选参数透传 |
| P1-29 | ops `skipped_by` 信任请求体可伪造；`traceId` 进入幂等哈希破坏重试；`DEGRADED` 失败态被幂等缓存 | 操作员取 JWT、哈希排除 traceId、失败不入缓存 |

## 三、P1 部分修复（12 项）

| ID | 仍存在的问题 |
| --- | --- |
| P1-03 | 幂等键仍全局唯一，未按账号/租户隔离，不同用户同键仍互相阻塞 |
| P1-04 | 前端角色绑定仍复用上次弹窗残留的 `form.roles` |
| P1-06 | `listOutbox` 仍把两张表自增 id 合并返回，靠请求体 `subscriberService` 区分 |
| P1-10 | 仍可挂过去日期号源；挂号费无下界校验；排班不校验医生与科室匹配 |
| P1-12 | 退费成功仍把 `paymentStatus` 置 `CANCELLED` 而非 `REFUNDED`；`callNext` 漏 `dispatchNewEvents()` |
| P1-13 | 改手机号不同步 `auth-service`；改证件号不重判；分诊科室未过滤 `ENABLED/triageEnabled` |
| P1-20 | `createDraft` 不校验就诊状态；ADMIN 开方时 `doctorStaffId=null`；撤回失败仍返回 200 |
| P1-22 | 仍只有 billing/prescription/registration 有 Outbox Dispatcher，其余事件永留 `NEW` |
| P1-23 | 前端 `status.includes("REFUND")` 仍把已退费判为退费中，阻断归档 |
| P1-24 | Prompt 模板含 `{}` JSON 大括号仍会渲染崩溃 |
| P1-27 | `/api/ai/records` 仍先 `limit(20)` 再按用户过滤，普通用户常拿空列表 |
| P1-30 | 前端子项：非 401 的 `AUTH_REQUIRED` 不触发刷新/登出；`ROOT` 被覆盖为 `ADMIN`；SSE 丢弃 `event.data`；WS 用旧 token 无限重连；通知列表写死 8 条 |

## 四、P2 剩余（未修 7 + 部分 3）

**完全未修**

| # | 问题 |
| --- | --- |
| 3 | 网关接受 URL Query `?access_token=` 并优先于 Header（JWT 泄露到日志/Referer） |
| 12 | 时区分裂：registration/patient 用 `serverTimezone=UTC`，catalog 与 Compose 用 `Asia/Shanghai` |
| 16 | Prompt 模板编辑草稿立即 `setActive(false)` 致线上该场景 404；回滚不关闭其他活跃模板 |
| 18 | 流式片段每次全量读取历史（O(N²)）、`hasMore` 硬编码 `false`（`BusinessAiStreamController` `@Valid` 已在 P1-25 补齐） |
| 20 | `catalog-service` 分页 `size` 无上限、任意 `sortBy` 可致 500/DoS |
| 21 | 前端路由守卫每次导航强制 `syncSession(true)` 双请求；日结状态映射 `CREATED` vs 后端 `GENERATED` |
| 22 | HarmonyOS 模块为静态伪实现且硬编码明文公网 IP，登录无网络校验 |

**部分修复**：#11 仅部分服务配置 `RestClient` 超时；#15 医技/处置仍存在 `GET /tasks/{id}` 归属拒绝、纠错不更新 `executionSummary`、报告复核忽略乐观锁、影像叠加框写死坐标；#17 病历回流键名仍错配（`doctorProvidedContent` vs `doctorProvidedContext`）。

## 五、P3 剩余（未修 3 + 部分 1）

| # | 问题 |
| --- | --- |
| 8 | `medical-tech` `V9_0_0` 漏删 `image_ai_analysis_record`；outpatient 生产代码残留 `"test"`/`"persist-test-"` 过滤；允许多条主诊断 |
| 9 | `SettlementStatus.CONFIRMED` 为不可达死状态；`Pharmacy/PrescriptionAuthenticationToken` 丢弃 Authorities |
| 10 | 缺关键复合索引（`knowledge_chunk(index_version,scenario,enabled)`、`ai_interaction_record(patient_id)`；`notification_delivery(notification_id,topic)` 唯一约束已在 P1-28 补齐） |
| 11（部分修复） | 后端单测文件已扩充至 **70+ 个**（覆盖全部 18 模块含 `ops-service`、资金/药房/挂号状态机/Redis/Resilience4j/MCP/AI 驾驶舱），另新增 Python 侧车 `pytest`（11 条）与真环境全链路 E2E 脚本 `scripts/e2e-business-verify.mjs`（23 项）；前端仍缺 Vitest 单测 |

## 六、原建议处理顺序完成情况（答辩视角）

1. ~~**资金与发药一致性**：P0-13（内部路径业务字段）→ P0-14（药房 Outbox）→ P0-18（库存绕过）~~ — **已全部闭环**（`7bd9c04` / `e2e7cc1` / `79eae53`）
2. ~~**账号与越权**：P0-12（孤儿账号）→ P0-19（前端伪造联系人）→ P0-04（匿名会话）→ P0-06（Kingbase 读鉴权）~~ — **已全部闭环**（`f7992e7` / `30403a1`）
3. ~~**AI 与通知**：P1-25（场景越权）→ P1-26（流式取消/线程池）→ P1-28（通知并发）~~ — **已全部闭环**（`8316797` / `3b78f31` / `f4f3310`）
4. ~~**运维与安全收尾**：P2-19（Swagger 公开）→ P2-10（Docker）→ P2-13/14（金额与字段）~~ — **已全部闭环**（`d9ca625` / `313fab3` / `1a7c2aa`）
5. ~~**工程整洁**：P3-2/3/4/7/11（文档、临时文件、僵尸 Store、端口文案、测试）~~ — **P3-2/3/4/7 已闭环，P3-11 后端单测扩至 40 个**（`07ad8a5`）

> 剩余 34 项（主要为 P0-09 事务外迁、P1 细粒度权限/边界项与 P2/P3 优化项）可在后续迭代或答辩说明中按需推进。
