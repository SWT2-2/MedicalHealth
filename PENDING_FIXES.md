# 未闭环缺陷清单（PENDING_FIXES）

> 基线：`872bd31`（第二轮修复完成后）
> 来源：[code_review_audit_report.md](code_review_audit_report.md)，共 84 项
> 当前覆盖：**已修 32 / 部分修复 28 / 完全未修 24** —— 本清单记录「部分修复 + 完全未修」共 **52 项**
> 判定方式：逐项静态对照源码，行号以基线提交为准；已修项见 [FIXES_APPLIED.md](FIXES_APPLIED.md) 第十二、十三节

## 一、P0 剩余（8 项，均为「部分修复」，无完全未修）

| ID | 现状（已修 / 未修） | 建议下一步 |
| --- | --- | --- |
| P0-04 | 匿名调用接管**患者**会话已封堵（403）；匿名会话（`patientId=null`）仍可被任何人凭 `sessionId` 读取/覆写 | 匿名会话发放一次性 token，或禁止按 id 回读历史 |
| P0-06 | Kingbase 演示页 XSS 已转义、写接口已有令牌校验；**GET 查询接口仍无鉴权** | 读接口同样校验写令牌，或仅监听回环（当前已回环但接口仍裸奔） |
| P0-09 | Outbox 派发已改 `afterCommit`；**远端 HTTP 写调用仍在未提交事务内**（挂号→收费/患者、处方→药房、药房→收费等） | 改为 Outbox/补偿驱动，把远端调用移出事务 |
| P0-12 | 停用失败会记录 `PERMISSION_SYNC_FAILED`；**建号失败仍 rethrow 导致回滚**，auth 侧遗留孤儿账号；`disable` 无 `@Valid`/`@NotBlank` | 失败状态用 `REQUIRES_NEW` 落库 + 孤儿账号补偿清理 |
| P0-13 | 患者路径已清空客户端 `businessType/businessId/operatorId`；**收费员/内部路径仍落库请求体字段** | 内部接口强制从 `ChargeBill` 与 JWT 派生 |
| P0-14 | 处方退费已联动取消发药单；**药房仍无 Outbox Dispatcher**，`PharmacyReturnCompletedEvent` 无消费者、退药终态不回写处方 | 给药房补 Dispatcher，处方消费退药完成事件 |
| P0-18 | `lockedQuantity`/`drugId` 已禁改、`stock>=locked` 已校验；**update 仍可直写 `status=DISABLED` 绕过停用锁**；扣减仍 `Math.max(0,…)` 吞负库存；无按 `drugId` 排序的悲观锁 | 停用统一走 `disableInventory`，扣减改原子条件 SQL |
| P0-19 | 窗口建档冲突已返回 409 并校验姓名/生日；**前端仍硬编码伪造紧急联系人**（`services.ts:120-121,169-170`） | 删除前端硬编码，改为真实录入/可空 |

## 二、P1 完全未修（10 项）

| ID | 问题 | 建议下一步 |
| --- | --- | --- |
| P1-05 | 种子迁移 `staff_id` 重复（1 与 121），`V1_11_0` 更新不存在的用户名 `doctor_resp_linyuchen`（报告部分过时：`findByStaffId` 已无调用方） | 清理重复种子、修正用户名，补唯一约束前先审计 |
| P1-09 | 患者可遍历员工手机号/工号与医生私有处方模板（`StaffController`、`CatalogItemController` 无角色/归属校验） | 加角色校验 + 手机号脱敏 |
| P1-11 | AI 排班 `requireAdmin` 写在幂等 Lambda 内，重放可绕过；`createScheduleSuggestion` 忽略 AI 结果固定早/晚班 | 鉴权移出 Lambda，真正使用 AI 返回 |
| P1-14 | `outbox_delivery` 旧 `NOT NULL` 列（`consumer`/`status`）未清理；当前无 JPA 插入路径，属潜伏 | 迁移中 DROP 旧列或补列映射 |
| P1-17 | 医技 `extraInput.putAll()` 在服务端上下文之后执行，可覆盖 `patientId/taskId/itemName`（Prompt 注入） | 客户端输入先放、服务端权威字段后放或直接拒绝保留键 |
| P1-19 | 生产退费审批仍暴露 `simulateFailure: true`；患者账单查询静默丢弃全部筛选参数 | `simulateFailure` 仅 dev profile；筛选参数透传 |
| P1-25 | 患者可调用医生/管理类 AI 场景（可伪造全院 CRITICAL 告警），并可读 Prompt 模板与知识库片段 | 场景按角色白名单；知识库/模板接口加鉴权 |
| P1-26 | 流式取消不中断上游模型调用（仍扣费）、`newCachedThreadPool` 无界、`streamAccessToken` 永不过期 | 取消时 abort 上游、有界线程池、token 加 TTL |
| P1-28 | 通知已读并发插入重复回执（`NonUniqueResultException`）、WS `PONG` 与 `push` 并发写、事务提交前推送 | 唯一约束 + 会话写锁 + `afterCommit` 推送 |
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

## 四、P2 剩余（未修 11 + 部分 3）

**完全未修**

| # | 问题 |
| --- | --- |
| 3 | 网关接受 URL Query `?access_token=` 并优先于 Header（JWT 泄露到日志/Referer） |
| 10 | Docker 安全：`sh -c` 无 `exec`、root 运行、仅 1/16 服务有 healthcheck、前端端口绑全网卡 |
| 12 | 时区分裂：registration/patient 用 `serverTimezone=UTC`，catalog 与 Compose 用 `Asia/Shanghai` |
| 13 | 金额精度：`unitPrice`/退款金额缺 `@Digits`，多行舍入可能漂移 |
| 14 | 字段长度与 DB 不匹配（`item_name` 128/256、`content_json`/`report_content` 4000、`chief_complaint` 512） |
| 16 | Prompt 模板编辑草稿立即 `setActive(false)` 致线上该场景 404；回滚不关闭其他活跃模板 |
| 18 | 流式片段每次全量读取历史（O(N²)）、`hasMore` 硬编码 `false`、`BusinessAiStreamController` 漏 `@Valid` |
| 19 | Swagger/OpenAPI 与 `/api/internal/**` 契约公开且无生产开关 |
| 20 | `catalog-service` 分页 `size` 无上限、任意 `sortBy` 可致 500/DoS |
| 21 | 前端路由守卫每次导航强制 `syncSession(true)` 双请求；日结状态映射 `CREATED` vs 后端 `GENERATED` |
| 22 | HarmonyOS 模块为静态伪实现且硬编码明文公网 IP，登录无网络校验 |

**部分修复**：#11 仅部分服务配置 `RestClient` 超时；#15 医技/处置仍存在 `GET /tasks/{id}` 归属拒绝、纠错不更新 `executionSummary`、报告复核忽略乐观锁、影像叠加框写死坐标；#17 病历回流键名仍错配（`doctorProvidedContent` vs `doctorProvidedContext`）。

## 五、P3 剩余（8 项）

| # | 问题 |
| --- | --- |
| 2 | 文档/路径失效：`docs/` 目录不存在、无 `./mvnw`、`harmony/` 与 `database/` 路径已迁移 |
| 3 | 临时文件与本机路径入库：`frontend/_safearea_verify.mjs`、`local.properties`（`.gitignore` 规则失效） |
| 4 | 11 个完全未被引用的僵尸 Pinia Store |
| 7 | `PatientClientProperties` 默认端口 8104（应为 8103）；`medical-tech`/`treatment` 缺 `MEDICAL_RECORD_SERVICE_URL`；`Knife4jConfig` 文案复制粘贴 |
| 8 | `medical-tech` `V9_0_0` 漏删 `image_ai_analysis_record`；outpatient 生产代码残留 `"test"`/`"persist-test-"` 过滤；允许多条主诊断 |
| 9 | `SettlementStatus.CONFIRMED` 为不可达死状态；`Pharmacy/PrescriptionAuthenticationToken` 丢弃 Authorities |
| 10 | 缺关键复合索引（`knowledge_chunk(index_version,scenario,enabled)`、`ai_interaction_record(patient_id)`、`notification_delivery(notification_id,topic)` 唯一） |
| 11 | 测试覆盖不足：17 模块仅 16 个单测文件，前端零单测，并发/跨服务/安全回归缺失 |

## 六、建议处理顺序（答辩视角）

1. **资金与发药一致性**：P0-13（内部路径业务字段）→ P0-14（药房 Outbox）→ P0-18（库存绕过）
2. **账号与越权**：P0-12（孤儿账号）→ P0-19（前端伪造联系人）→ P0-04（匿名会话）→ P0-06（Kingbase 读鉴权）
3. **AI 与通知**：P1-25（场景越权）→ P1-26（流式取消/线程池）→ P1-28（通知并发）
4. **运维与安全收尾**：P2-19（Swagger 公开）→ P2-10（Docker）→ P2-13/14（金额与字段）
5. **工程整洁**：P3-2/3/4/7/11（文档、临时文件、僵尸 Store、端口文案、测试）

> 若答辩只演示三条主线（挂号→就诊→收费/发药），建议至少先完成第 1 组；其余可作为“已知风险”在答辩说明中提及。
