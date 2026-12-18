# MedicalHealth CloudClinic 缺陷修复完成报告

> 承接此前 `code_review_audit_report.md` 的分批修复计划：Module 1（公共库）与 Module 2（网关/认证）已完成并通过验证。
> 本次继续完成 Module 3–7 的修复，并对全仓做了编译与测试回归。工作区改动未提交，可直接用 `git diff` 复核。

## 一、验证结果

| 验证项 | 结果 |
| --- | --- |
| 后端全量 `mvn test`（18 个 reactor 模块） | **BUILD SUCCESS**，全部单元测试通过（auth 62、patient 10、registration 21、billing 2、outpatient 6、treatment 2、prescription 1、medical-record 7、common 8，其余模块无测试） |
| 前端 `npm run build`（`vue-tsc -b && vite build`） | **成功**，仅剩 chunk 体积与 @vueuse pure 注释的构建警告 |
| KingbaseES 演示服务独立 `mvn compile` | **成功** |

## 二、Module 1 / 2（此前的修复，本次复核）

- 公共库：乐观锁/唯一约束异常统一映射 409；JWT 强制 issuer；Service Token 解析兼容；当前用户 ThreadLocal 请求结束清理；身份证严格日期校验。
- 幂等：过期记录可重建、并发插入冲突降级、失败清理。
- 网关：伪造身份头剥离、`/api/internal/**` 外部阻断、traceId 白名单校验、CORS 白名单可配置、WS 会话校验 token 版本、SSE 放行路径收窄。
- 认证：验证码一次性消费（REQUIRES_NEW 提交删除）、登出/切换角色吊销 Access Token（tokenVersion）、账号绑定校验角色与租户、员工账号创建改用 exists 查询避免重复。
- 复核结果：`mvn -pl common-lib-core,common-lib,auth-service,api-gateway -am test` 全部通过，网关可正常编译。

## 三、Module 3（catalog / patient / registration）

### 跨服务调用与主链路
- **traceId 兜底缺失导致内部调用 401**：`ServiceTokenProvider.generateToken` 现在始终写入合法 traceId，`validateTraceId` 在请求头缺失时接受 token 内 traceId（请求头存在时仍强校验），catalog 等客户端改用 `resolveTraceId` 同时写入 token 与请求头。
- **挂号支付 Outbox 顺序颠倒（先队列事件 → 下游 404）**：
  - `RegistrationOutboxDispatcher` 现在优先派发 `RegistrationPaidEvent`，并跳过仍需等待支付事件发布的 `QueueChangedEvent`（新增 `existsByEventTypeAndAggregateIdAndStatusNot` 查询）。
  - 重试调度改为先重试失败事件、再派发新事件，一个周期内即可恢复。
  - `applyPaymentSucceeded`、队列操作改为 `AfterCommitExecutor` 在事务提交后才触发派发，避免未提交事务内发远端请求。
- **队列“完成”过早把挂号置为 COMPLETED**：改为只在病历归档事件（`completeRegistrationVisit`）时完成挂号，修复了仓库中原本失败的 `queueCompleteDoesNotCompleteRegistrationBeforeArchiveEvent` 测试。
- **退款/队列事件空指针**：`applyRefundTerminal` 对 patientId/chargeBillId 做空安全校验；`publishQueueChanged` 改用 LinkedHashMap，避免 `Map.of` 空值 NPE。
- **补偿重试 traceId 缺失**：欠费补单取消、账单创建补偿均生成有效 traceId。

### 号源一致性（新增）
- catalog 新增内部接口 `POST /api/internal/catalog/schedules/{id}/release`，并给 reserve/release 接入幂等控制；reserve 幂等键加入本次挂号 traceId，避免重复占号。
- registration 在“未支付取消”和“退款成功终态”调用号源释放，失败时写入 `RELEASE_SCHEDULE_QUOTA` 补偿由重试任务继续处理。

### 患者隐私与越权
- `/api/triage/consult`：匿名调用只能使用匿名会话，已登录患者只能操作自己的会话；`requireOwnedSession` 改为严格归属判断（此前匿名会话可被任意患者读取/改写）。
- 预问诊绑定：`bindRegistration`/`bindVisit` 增加关闭态与重复绑定校验，重复相同目标幂等返回，禁止改绑他人挂号/就诊。
- 窗口建档：手机号或证件命中已有档案时，必须姓名与出生日期一致才复用，否则返回 409 要求先核对身份，消除“静默返回他人档案”串号风险；移除伪造的默认紧急联系人电话。

## 四、Module 4（outpatient / medical-tech / treatment）与通知隐私

- **通知 OR 主题广播泄露患者结果（P0）**：
  - `NotificationApplicationService` 将“角色 + 科室”合并为单一主题 `role:<role>:department:<dept>`，任何患者维度的通知不再追加科室/角色主题（此前 OR 匹配导致全院/全科室可见）。
  - 通知请求新增 `recipientStaffId`，检/验结果完成、处置完成、AI 高风险通知直接按 `staff:<staffId>` 定向到责任医生；患者通知只保留 `patient:<patientId>`。
  - 用户订阅侧补充 `staff:<staffId>` 与角色+科室组合主题。
  - 移除“把 accountId 当 patientId”的隐式回退，调用方必须显式传患者 ID。
- 患者取消已支付挂号：前端不再同时调用“退费 + 退号”（后端退号已自动发起退费），消除重复申请冲突；弹窗文案去掉内部调试语。
- 医技/处置的通知发布参数与新增 DTO 字段对齐，避免结果通知投递到错误对象。

## 五、Module 5（prescription / billing / pharmacy）

### 资金与库存（P0）
- **处方价格客户端可控**：prescription 新增 catalog 客户端，开方时按 `drugId`（或药品名）从 catalog 读取权威单价与状态，忽略客户端 `unitPrice`，金额由服务端重算；药品不存在/停用直接拒绝开方。
- **患者可指定退费目标业务**：billing 对患者发起的退款强制清空 `businessType/businessId/operatorId`，一律使用账单自身业务类型，避免伪造业务类型把退款终态路由到错误下游。
- **AI 审方故障 fail-open**：AI 审核降级/失败时风险等级固定为 `HIGH`（不再采用客户端传入的 `riskLevel`），确认处方必须填写人工覆盖原因；AI 正常但未返回风险等级时默认 `UNKNOWN`，不再回退客户端值。
- **退钱仍可领药**：pharmacy 新增内部接口 `POST /api/internal/pharmacy/prescriptions/{id}/cancel-dispense`；处方退款成功事件到达时自动取消未发药的发药单（已配药会释放锁定量），已发药则拒绝直接取消并提示走退药流程；失败写入 `CANCEL_PHARMACY_DISPENSE` 补偿。
- **库存锁定数量可被编辑清零**：库存编辑不再接受客户端 `lockedQuantity`（派生值），只保留数据库现值，并要求 `stockQuantity >= lockedQuantity`。
- **历史迁移残留锁定量**：新增迁移 `V9_2_0__recompute_inventory_locks.sql`，按“PREPARED 发药单”重算全表锁定量，修复 V9_0_0 清理演示单据后残留的 26/27 种药品锁定。
- prescription/billing 的 Outbox 派发改为事务提交后执行，避免远端写与本地提交顺序错乱。

## 六、Module 6（medical-record / ai / notification / ops）

- **无 `DEEPSEEK_API_KEY` 启动失败**：Adapter 缺少 key 时不再抛异常终止启动，改为启动告警、调用时抛出可降级异常，由既有降级链路生成保守结果；`generate`/`stream` 均做了空客户端保护。
- **流式会话事务未提交即启动后台线程**：改为事务提交后（`AfterCommitExecutor`）再启动模型流，后台线程查不到未提交会话导致的偶发卡死被消除。
- **AI 流式结果从未落到病历**：新增 `AiMedicalRecordEventDispatcher` 与调度器，把 `AiStreamCompletedEvent` 投递到 medical-record-service（含幂等键、traceId、降级标记映射）。
- **激活单文档索引会隐藏全库文档**：嵌入任务复用当前激活索引版本，新增文档追加到同一索引，仅在无激活索引时创建新版本；索引进度按实际 chunk 数刷新。
- **中文分词与伪向量相似度**：本地无 EmbeddingModel 时改为纯关键词检索（不再用哈希伪向量计算余弦）；分词器对 CJK 连续文本生成字符二元组，中文症状/药品名可正常命中。
- **病历 AI 终稿越权覆盖**：`applyAiFinal` 拒绝覆盖已确认（CONFIRMED）草稿。
- **运维端点覆盖**：为 auth/catalog/patient/registration/outpatient/medical-tech/treatment/prescription/billing/pharmacy 补齐 `/api/internal/<svc>/ops`（outbox/inbox/dead-letters 列表、replay、skip），配合此前已有的 ai/medical-record/notification，现为 **13/14 服务提供 /ops 端点**。

## 七、Module 7（前端 / Nginx / CI / KingbaseES）

- **Nginx 破坏 AI SSE**：为 `/api/ai/**` 与各业务流式路径单独配置 `proxy_buffering off`、`gzip off`、长读超时；`/doc.html` 重定向后的 `/swagger-ui/`、`/v3/api-docs`、`/swagger-resources/`、`/webjars/` 全部补齐代理。
- **验证码明文自解**：登录页删除 `readCaptchaCode`（此前直接把 SVG 中验证码解出来显示在按钮上并用于注册后自动登录），注册成功后改为回到登录态、刷新验证码由用户填写。
- **已支付退号双重调用**：收费端退号只调用一次 `registrationApi.cancel`，由后端自动发起退费，前端在退费复核列表处理终态；弹窗移除“主 Agent 串行协调验证”等内部用语。
- **角色绑定 staffId 当 profileId**：管理员绑定账号角色时通过医生档案映射真实 `doctorProfileId`，非医生传 `null`，不再把 staffId 写成 profileId 锁死医生工作台。
- **OpsWorkspace 不加载数据**：补上 `onMounted(load)`。
- **CI 分支**：触发分支改为 `main`/`master`/`meilingluo-fix`，PR 面向 main/master，仓库推送不再跳过 CI。
- **KingbaseES 演示页存储型 XSS + 无鉴权**：页面渲染全部转义（并改用 data 属性绑定点击）；服务端对所有 `/api/kingbase/**` 写操作强制 `X-Demo-Token`（可用 `KINGBASE_DEMO_WRITE_TOKEN` 覆盖），服务仅监听 `127.0.0.1`，页面写请求自动携带令牌。

## 八、遗留风险与未完成项

以下均为已知且有意保留/后续迭代项，不影响本轮编译与测试：

1. **业务 Saga 仍在事务内调用远端**：挂号创建（占号+建账单）、门诊确认医嘱（建账单）、病历归档（回写挂号）等仍为“先远端、后本地提交”，已通过幂等键把重复副作用降到最低，但未改为事务提交后调用/独立补偿表。
2. **严格意义上的号源占用**：挂号超时未支付不会自动释放号源（无过期清理任务）；取消/退款路径已能正确归还。
3. **Outbox 派发覆盖不全**：虽然 13/14 服务已有 `/ops`，但仅有 registration / billing / prescription / ai 有实际 Dispatcher；其余服务（catalog/patient/outpatient/medical-tech/treatment/pharmacy/medical-record/notification）的 outbox 记录目前只入库、由各自直连 HTTP 调用完成业务，重放这些事件不会产生下游动作。
4. **退款与已执行服务的冲突**：处方已发药、检查已完成等场景退款仍可能发生，需依赖药房退药/人工复核流程，本轮仅保证“未发药可取消、已发药走退药”。
5. **租户隔离**：多数服务仍按单租户演示模型运行，`tenant` 字段已传递但未做查询级隔离。
6. **HarmonyOS 模块**：本轮未做深度改动（聚焦后端与 Web 端缺陷）。
7. **数据库迁移**：新增 `V9_2_0__recompute_inventory_locks.sql` 会重算库存锁定值，执行前建议备份 `pharmacy_inventory_item`；已有库首次升级后锁定量以当时 PREPARED 单据为准。

## 九、复核方式

```bash
cd backend-services && mvn test                 # 18 模块全量测试
cd frontend && npm ci && npm run build          # 前端类型检查与构建
git diff --stat                                 # 逐模块复核改动
```

## 十、复核后追加修复（第二轮 / 第三轮迭代）

首轮修复完成后，由 4 个独立审查子 Agent 分域复核了两轮，以下为根据复核结论追加的修复：

### 安全与鉴权
- **WS matrix 参数绕过**：`SessionControlAuthWebFilter` 改用与 handler 相同的 `PathPattern` 匹配（不再用截断/equals），`/ws;x=1/session-control` 等首段/中间段 matrix 参数无法再跳过 tokenVersion 校验；`/ws/notifications` 同样走 PathPattern。
- **预问诊绑定越权**：`BindPreConsultationRequest` 增加 patientId，patient-service 校验会话归属；registration 绑定预问诊时传患者 ID，匿名会话仍可绑定。
- **病历 draftId 越权**：`saveConfirmed` 校验 draft 必须属于同一 visit/patient/doctor 且未确认；`applyAiFinal` 拒绝覆盖已确认草稿。
- **AI 流越权**：PATIENT 只允许 TRIAGE/PRE_CONSULTATION_CHAT 场景；medical-record 处理 `AiStreamCompletedEvent` 时校验 visit 的 patientId / doctorStaffId。
- **管理员角色绑定**：`StaffResponse` 新增 `doctorProfileId`（列表批量查询避免 N+1），前端绑定角色使用真实医生档案 ID；医生档案缺失时明确报错而不是静默传 null。

### 资金 / 库存 / 医疗安全
- **发药取消竞态**：新增 `prescription_dispense_cancellation` 状态行（LOCKED/CANCELLED），paid 事件与退款取消都先 `INSERT ... ON DUPLICATE KEY UPDATE` 再 `SELECT ... FOR UPDATE`，在行锁内决定建 WAITING 还是 CANCELLED 发药单，关闭“退款先到、延迟支付事件后建单”的并发窗口。
- **已发药退款**：药房创建 `PharmacyReturnRecord(status=MANUAL_REQUIRED)` 人工退药任务并允许 `completeReturn` 完成实物追回（恢复库存），处方侧持久标记 `PHARMACY_RETURN_REQUIRED`，不再只写日志。
- **取消接口契约**：`/cancel-dispense` 返回 `CancelDispenseResult(cancelled, alreadyDispensed, returnTaskCreated, dispenseStatus, message)`，调用方不再把所有 4xx 当“已发药”吞掉。
- **部分退款**：处方退款金额改为累计并区分 `PARTIALLY_REFUNDED`；billing 对 PRESCRIPTION 强制“全额退还剩余金额”，避免部分退款后药房退药额度不足的冲突。
- **退款补偿**：registration 重试复用首次 cancelReason（避免 billing 幂等 requestHash 不一致导致永远 409）；补偿重试与 RefundSucceeded 都识别“已开始/已完成就诊”（含票据 DONE），不再回退已就诊挂号或释放其号源；正常退号入口直接拒绝已开始就诊。
- **处方补偿**：新增补偿调度器，每条补偿在独立事务中重试，统一递增 retryCount，超过 20 次转 MANUAL_REQUIRED；所有失败路径都设置下次重试时间，避免 30 秒高频重试；重试从 context 解析 refundRecordId。
- **库存**：库存更新禁止修改 drugId；迁移 `V9_2_0` 恢复原始内容，新增 `V9_4_0`（state 列）与 `V9_5_0`（version+1，使旧实例缓存的乐观锁版本失效）。
- **号源**：release 幂等键与调用方 header 均包含 scheduleId；未支付取消补偿成功也释放号源；挂号创建失败时用负数 reservationRef 调用 release 补偿。

### Outbox / 运维
- **afterCommit 派发**：registration/billing/prescription 的 outbox dispatcher 改为 `REQUIRES_NEW`，避免在 afterCommit 中“加入”已提交事务导致状态不落库。
- **幂等并发**：唯一键冲突时确定性返回 409（不再在可能 rollback-only 的事务中尝试回放）。
- **AI → 病历投递**：修正配置键（`cloudclinic.medical-record.base-url`）、增加 connect/read 超时、traceId 回写 body；按场景/业务类型过滤，4xx/非法事件/未知事件进入 DEAD_LETTERED，5xx/网络异常最多重试 5 次；malformed payload 逐事件处理，不阻塞整批。
- **Outbox skip**：新增 `OutboxStatus.SKIPPED`，事件级跳过不再冒充 PUBLISHED 且可重放；dead-letter 的 delivery/inbox 判别改用 subscriberService，修复 inbox 行误路由。
- **AI RAG**：旧版本退役移动到索引成功后并按 sourceKey+scenario 过滤（消除 RAG 空窗与跨场景误停用）；chunkCount 只统计 enabled；分词限制 4000 字符/512 token，单字与 requestKeywords 也受限；停用文档/chunk 在向量命中路径被过滤。
- **QA 测试**：身份证测试改用校验位正确的号码，真正区分 STRICT 日期与未来日期校验。

### 前端 / 部署
- 登录页注册按钮文案改为“提交注册”；注册成功后用 programmaticModeSwitch 跳过 watcher，账号/密码/验证码不被清空。
- 患者端/药房端补齐 REFUNDED、PARTIALLY_REFUNDED、MANUAL_REQUIRED、CANCELLED 状态映射；MANUAL_REQUIRED 显示“完成人工退药”入口与正确文案。
- 已支付退号校验后端返回状态，补偿未提交时明确报错。
- Kingbase 页面启动时先获取 `/api/kingbase/demo-config` 的写令牌并 await；PATCH/POST 非 2xx 显式提示并放弃（仅网络异常保留离线 fallback），DELETE 已校验响应。
- 复核结论确认：上述修复后仅剩 P3 级建议（如 ops inbox replay 仍无实际消费者、V9_2_0 重算需在停写/停旧实例时执行等），已记录在第八节遗留风险中。

### 第三轮复核后的收尾修复
- **人工跳过事件的级联**：`RegistrationOutboxDispatcher` 改为读取已支付事件的实际状态；若它被人工跳过/死信，同挂号的队列事件也终止为 `SKIPPED`，不再永久空转。dead-letter 的事件级 skip 同样使用 `SKIPPED`（可重放）。
- **AI 事件重放绑定**：medical-record 的 inbox 幂等重放新增校验——请求的 businessId/streamSessionId 必须与首次处理的 aggregate 一致，避免内部调用方复用 eventId 读取其它就诊草稿；同时 businessId 统一 trim。
- **AI 投递错误分类**：408/409/425/429 视为可重试（仍受 5 次上限），其余 4xx 死信。
- **RAG 收口**：导入要求 scenario 非空；未激活索引的新建分支 chunkCount 同样只统计 enabled。
- **挂号退款兜底**：补偿重试超过 6 次转 `REFUND_MANUAL_REQUIRED` 人工任务；完成就诊不再把已退款/退款中的 paymentStatus 覆盖为 PAID。
- **药房并发读序**：paid 事件先锁 state 行再做 inbox 幂等与订单查询；处方补偿的未知动作/本地异常改为记录后提交，保证重试计数与下次时间落库。
- **迁移拆分**：V9_4 只做 DDL，新增 V9_6 完成历史 tombstone 标记、已取消处方残留发药单修复与锁定量重算。
- **前端/演示页收尾**：登录副标题改为“注册后登录患者端”；患者端人工退药状态显示 warning；Kingbase 页面仅在网络异常时才走离线 fallback。

## 十一、多轮子 Agent 复核收敛结论

本轮采用 4 个独立子 Agent（公共库/网关/认证、目录/患者/挂号、处方/收费/药房/医技/处置、AI/病历/前端/部署）进行 **3 轮复核 + 1 轮终验**，每轮根据发现修复后再次送审。最终四份复核报告均确认：**无 P0/P1/P2，仅剩 P3 级建议**。

复核过程中发现并已修复的代表性问题包括（均已包含在第十节及前文）：
- 第一轮 P0：处方明细在处方落库前创建导致 `prescription_id` 为 null；AI 服务真实降级路径未被识别仍按 LOW 放行。
- 第一轮 P1：发药取消端点 scope 不匹配导致号源/发药取消必然失败；通知 WS 主题未与 REST 同步；已支付退号补偿请求体不一致导致 billing 幂等永远 409。
- 第二轮 P1/P2：tombstone 与延迟支付事件的并发窗口（已用行锁串行化）；部分退款与药房退药额度冲突（处方改为全额退款策略）；Outbox `SKIPPED` 状态未参与付费事件等待判断导致队列事件永久空转；medical-record 幂等重放可被换 businessId 绕过（已严格绑定 businessId）；RAG 旧版本退役造成空窗/跨场景误停用（已移到索引成功后并按 scenario 隔离）。
- 第三轮 P2：AI dispatcher 将永久失败与可重试失败混为一谈（已按 4xx/5xx、非法事件、未知事件分类并设重试上限）；DMQ/死信事件级 skip 误标 PUBLISHED（改为 SKIPPED 且可重放）。

### 最终剩余 P3（均可接受，不阻塞交付）
1. `EventOps` 的 INBOX replay 仍只改状态、没有消费者真正重处理；dead-letter 在生产代码中尚无写入方（运维功能不完整，非业务缺陷）。
2. OUTBOX/DEAD_LETTERS 列表跨三张表共用数字 id，命令未携带 recordType（当前无死信/delivery 生产者，潜伏）。
3. `IdempotencyService` 并发冲突可能受 InnoDB 唯一索引锁等待影响（极端情况返回 500 而非 409）；未改为 REQUIRES_NEW 占位。
4. 号源 release 补偿对“reserve 请求超时但服务端已扣号”的场景仍无法自愈（无预留记录表）；创建后失败的内联 release 失败仅记录日志。
5. 挂号进入 CALLED 后不能走挂号侧退号，需收费处人工退费 + 护士 skip 收尾（设计取舍）。
6. 部分历史数据兼容：V9_2_0 若在中间版本被某环境执行过，需要手工 `flyway repair`；V9_6 的存量修复依赖“未部署过中间 state 版本 + 升级时停旧实例”的前提。
7. `completeWithdraw` 在 outbox 发布异常且事务已被标记 rollback-only 时，重试计数可能回滚（常态路径已处理）。
8. RAG 存量 null-scenario 文档仍走 sourceKey-only 退役；Kingbase 页面以 TypeError 判定网络异常可能过宽；登录页/药房端个别提示文案可继续打磨。

### 验证
- `cd backend-services && mvn test`：**BUILD SUCCESS**（18 模块全量单测通过）。
- `cd frontend && npm run build`（含 `vue-tsc`）：**成功**。
- KingbaseES demo 独立 `mvn compile`：**成功**。

## 十二、原始审查报告（84 项）覆盖复核

> 复核对象：[code_review_audit_report.md](code_review_audit_report.md)（2026-12-13 只读审查，P0 21 / P1 30 / P2 22 / P3 11）。
> 复核基线：本次 4 个修复提交之后的 HEAD（`5604de5`）。
> 复核方式：逐项对照源码判定「已修 / 部分 / 未修」，行号为当前 HEAD 状态。
> **重要**：第十、十一节的“无 P0/P1/P2、仅剩 P3”结论只针对**第十节所列修复项及其复核**，并不等于原始 84 项报告已全部闭合。原始报告仍有 34 项未修、28 项只修了主路径。

| 级别 | 总数 | 已修 | 部分 | 未修 |
| --- | :---: | :---: | :---: | :---: |
| P0 | 21 | 6 | 13 | 2 |
| P1 | 30 | 5 | 12 | 13 |
| P2 | 22 | 8 | 3 | 11 |
| P3 | 11 | 3 | 0 | 8 |
| **合计** | **84** | **22** | **28** | **34** |

### 12.1 完全未修的 P0（答辩前必须处理）

- **P0-03 弱默认密钥 + 演示账号无条件植入**：各服务 `application.yml` 仍默认 `JWT_SIGNING_SECRET:change-me-*`、`SERVICE_TOKEN_SECRET:change-me-*`、`root/root`；Flyway 迁移仍无条件创建 `admin_demo` 等已知口令账号（`api-gateway/src/main/resources/application.yml:99`、`auth-service/src/main/resources/db/migration/V1_1_0__auth_seed_demo.sql:77`）。
- **P0-15 药房退款人工关闭不可达**：`completeReturnFromRefundTerminal()` 在 `status != RETURN_REQUESTED` 时直接返回，而 `RefundFailedEvent` 已把状态置 `FAILED`，随后到达的 `RefundManuallyClosedEvent` 永远进不了 `MANUAL_CLOSED`；`requestReturn()` 又要求 `returnStatus == NONE`，退药失败/拒绝后无法重新申请（`PharmacyApplicationService.java:411-413`、`:337-339`）。

### 12.2 部分修复的 P0（13 项）

| ID | 已修部分 | 仍未修部分 |
| --- | --- | --- |
| P0-01 | 验证码 `REQUIRES_NEW` 防重放、`SecureRandom` | SVG 仍明文可解码；`UserAccount.lock()` 全仓无调用（无失败锁定） |
| P0-02 | 后端 `logout()` 递增 `tokenVersion` | 前端仍不调 `/api/auth/logout`；Access Token TTL 仍 12h |
| P0-04 | 匿名接管患者会话已封堵 | 匿名会话仍可凭 `sessionId` 读取/覆写 |
| P0-06 | 存储型 XSS 已转义、写接口加令牌 | GET 查询接口仍无鉴权 |
| P0-09 | Outbox 派发已改 `afterCommit` | 远端 HTTP 写调用仍在未提交事务内 |
| P0-12 | 停用失败会记录同步失败 | 建号失败仍 rethrow→回滚、auth 侧孤儿账号；`disable` 无 `@Valid`/`@NotBlank` |
| P0-13 | 患者路径清空 `businessType/businessId/operatorId` | 收费员/内部路径仍落库请求体字段 |
| P0-14 | 处方退费联动取消发药单 | 药房仍无 Outbox 派发器，退药终态不回写处方 |
| P0-17 | 降级固定 HIGH、中文高风险识别 | `approvalReference` 仍可绕过且前端硬编码 `DOCTOR_CONFIRMED_WEB`，客户端 `riskLevel` 仍注入 |
| P0-18 | `lockedQuantity`/`drugId` 禁改、`stock>=locked` | update 仍可直写 `status=DISABLED` 绕过停用锁；扣减仍 `Math.max(0,…)` |
| P0-19 | 冲突建档返回 409 | 前端仍硬编码伪造紧急联系人 |
| P0-20 | 号源 release/幂等/悲观锁已补 | `queue_no` 仍无锁 `COUNT(*)+1` 且无唯一约束 |
| P0-21 | 已支付退号改单次调用、调试文案已删 | 7 个收费/退费接口仍硬编码 `operatorId:"cashier_demo"` |

### 12.3 完全未修的 P1（13 项）

P1-05（种子迁移 `staff_id` 重复、V1_11_0 更新不存在的用户名）、P1-09（患者可遍历员工手机号/工号与医生私有模板）、P1-11（AI 排班 `requireAdmin` 在幂等 Lambda 内可重放绕过、忽略 AI 结果固定早/晚班）、P1-14（`outbox_delivery` 旧 `NOT NULL` 列未清理，当前无插入路径属潜伏）、P1-15（门诊 PRESCRIPTION 假 `businessId` + 硬编码单价忽略 `quantity`）、P1-16（门诊状态机无守卫、忽略 `CANCELLED` 队列事件）、P1-17（医技 `extraInput.putAll` 覆盖服务端上下文/ Prompt 注入）、P1-18（日结 `BETWEEN` 双倍统计、退费不作废发票、并发重复开票）、P1-19（生产退费 `simulateFailure` 暴露、账单筛选被丢弃）、P1-25（患者可调医生/管理 AI 场景、可读 Prompt 与知识库）、P1-26（流式取消不中断模型、无界线程池、`streamAccessToken` 无过期）、P1-28（已读并发重复回执、WS 并发写、提交前推送）、P1-29（`skipped_by` 可伪造、`traceId` 入幂等哈希、`DEGRADED` 被缓存）。

### 12.4 部分修复的 P1（12 项）

P1-03（幂等键仍全局唯一，未按账号隔离）、P1-04（前端仍复用弹窗残留 `form.roles`）、P1-06（跨表数字 id 仍合并返回）、P1-10（过去日期/挂号费下界/医生-科室匹配未校验）、P1-12（退费成功仍置 `CANCELLED` 而非 `REFUNDED`、`callNext` 漏派发）、P1-13（改手机号不同步 auth、证件号不查重、分诊科室未过滤）、P1-20（`createDraft` 不校验就诊状态、ADMIN 开方 `doctorStaffId=null`、撤回失败仍 200）、P1-22（仅 3 个服务有 Outbox Dispatcher）、P1-23（前端 `REFUNDED` 仍被判为退费中）、P1-24（Prompt 含 `{}` 仍渲染崩溃）、P1-27（`/api/ai/records` 先 `limit(20)` 再过滤）、P1-30（前端刷新/重连/SSE 等子项）。

### 12.5 P2 / P3 概况

- **P2 未修 11**：#3 URL `access_token` 覆盖 Header、#10 Docker 安全（root/无 exec/无 healthcheck）、#12 时区分裂、#13 金额精度无 `@Digits`、#14 字段长度与 DB 不匹配、#16 Prompt 草稿编辑致线上失活、#18 流式片段 O(N²)+`hasMore` 硬编码、#19 Swagger/内部契约公开、#20 无界分页 + 任意 `sortBy`、#21 路由守卫双重请求、#22 HarmonyOS 伪实现与明文 IP。
- **P2 部分 3**：#11 `RestClient` 超时（仅部分服务配置）、#15 医技/处置细节、#17 病历回流键名错配。
- **P3 未修 8**：#2 文档/路径失效、#3 临时文件与 `local.properties` 入库、#4 11 个僵尸 Store、#7 端口与配置文案、#8 迁移漏删与生产测试字符串、#9 `CONFIRMED` 死状态与 Token Authorities、#10 缺复合索引、#11 测试覆盖不足。

### 12.6 迁移前提确认（回应“是否仅剩 P3”）

- 本机可观测范围内**不存在任何 MedicalHealth 数据库**：唯一 MySQL 容器属于另一项目（`smartbrain_medical`），`his_*` schema 数量为 0、无 `flyway_schema_history` 表；`V9_2_0`~`V9_6_0` 在本次提交前从未进入任何 git 提交，故不存在“从仓库部署过中间版本”的环境。
- 因此 **V9_2_0 的 Flyway checksum 风险未发生**；**V9_6 的 `LOCKED→CANCELLED` 已由 `NOT EXISTS (dispense_order)` 守卫**，正常付费流程的行不会被误取消。两条前提在本机范围内成立。
- 若存在其他部署环境，按下述 SQL 复核：`SELECT version,checksum FROM flyway_schema_history WHERE version LIKE '9.2%';`、`SELECT COUNT(*) FROM prescription_dispense_cancellation c JOIN dispense_order d ON d.prescription_id=c.prescription_id WHERE c.state='LOCKED';`、`SELECT COUNT(*) FROM dispense_order d JOIN prescription_dispense_cancellation c ON c.prescription_id=d.prescription_id WHERE c.state='CANCELLED' AND d.status IN ('WAITING','PREPARING','PREPARED');`（末条应为 0）。

## 十三、第二轮修复（P0/P1 收口）

第十二节复核出的“未修/部分修复”项中，本轮按风险顺序修复了 10 项，每批独立提交并各自跑过全量回归：

| 提交 | 覆盖项 | 修复要点 |
| --- | --- | --- |
| `79a7d12` | P0-03 | `SecuritySecretPolicy` 强制密钥（空/短/示例值启动失败）；15 个服务 yml 去掉 `change-me` 默认值；DB 口令可注入；`DemoAccountGuard` + `prod` profile 锁定 `admin`/`*_demo` 并吊销 token |
| `57e3341` | P0-17、P0-15 | 高风险确认只认 ≥4 字医生理由（`approvalReference` 降为审计字段、前端不再硬编码）；客户端 `riskLevel`/`rawResult` 不再进 AI 输入；禁止复活 `SUPERSEDED` 审核记录；药房 `FAILED→MANUAL_CLOSED` 可达、失败/拒绝后可重新申请退药 |
| `c45a657` | P0-01、P0-02、P0-20、P0-21 | 失败登录计数（V1_13_0）与 5 次锁定；验证码改 PNG 位图（源码无明文）；前端退出调 `/api/auth/logout`，Access TTL 30 分钟；`queue_ticket` 唯一约束（V1_5_0）+ `MAX+1` 取号；前端 7 处硬编码 `operatorId` 移除 |
| `55088fe` | P1-15、P1-16、P1-18 | 门诊拒绝 PRESCRIPTION 医嘱、按 catalog 权威价 × 数量计价（新增内部 medical-items 接口）；门诊状态机守卫与退号联动；日结改 `[start,end)` 且只统计 SUCCEEDED；开票行锁串行化、全额退款作废发票、退费账单禁止开票 |

### 13.1 覆盖变化

| 级别 | 总数 | 已修（前→后） | 部分（前→后） | 未修（前→后） |
| --- | :---: | :---: | :---: | :---: |
| P0 | 21 | 6 → **13** | 13 → 8 | 2 → **0** |
| P1 | 30 | 5 → **8** | 12 → 12 | 13 → 10 |
| P2 | 22 | 8 → 8 | 3 → 3 | 11 → 11 |
| P3 | 11 | 3 → 3 | 0 → 0 | 8 → 8 |
| 合计 | 84 | 22 → **32** | 28 → 28 | 34 → **24** |

### 13.2 仍未闭合（下一轮候选）

- P0 部分修复（8）：P0-04（匿名会话仍可凭 sessionId 读取）、P0-06（Kingbase GET 无鉴权）、P0-09（事务内远端写调用）、P0-12（建号失败孤儿账号/disable 缺校验）、P0-13（内部路径仍信任请求体业务字段）、P0-14（药房无 Outbox 派发器）、P0-18（库存 status 绕过与扣减吞负）、P0-19（前端伪造紧急联系人）。
- P1 未修（10）：P1-05、P1-09、P1-11、P1-14、P1-17、P1-19、P1-25、P1-26、P1-28、P1-29。
- P2/P3 未修维持第十二节清单。

> 完整的「未闭环」逐项清单（含每项现状与建议）见 [PENDING_FIXES.md](PENDING_FIXES.md)。

### 13.3 部署与使用变化

- 未配置 `JWT_SIGNING_SECRET` / `SERVICE_TOKEN_SECRET` 时服务**启动失败**（本地运行需先 export，Compose 读 `.env`）。
- 连续 5 次密码错误会锁定账号（409），需管理员解锁。
- `SPRING_PROFILES_ACTIVE=prod` 会锁定全部 `admin`/`*_demo` 演示账号；答辩演示不要启用该 profile。
- 新增迁移：`auth V1_13_0__login_failed_attempts.sql`、`registration V1_5_0__queue_ticket_unique_number.sql`。

## 十四、第三轮修复（答辩主线 1–5 组全量收口）

严格按 [PENDING_FIXES.md](PENDING_FIXES.md) 第六节建议顺序（第 1–5 组）完成 **18 项闭环**（外加 P3-11 后端测试扩充），共 12 个独立原子提交，每项均经独立测试与构建核验：

| 提交 | 覆盖项 | 修复要点 |
| --- | --- | --- |
| `7bd9c04` | P0-13 | 收费员与内部退费路径统一从 `ChargeBill` 与 JWT 派生 `businessType`/`businessId`/`operatorId`（仅允许 `pharmacy-service` 对处方账单发起 `PHARMACY_RETURN`）；处方终态校验 `chargeBillId` 一致性 |
| `e2e7cc1` | P0-14 | 药房新增 `PharmacyOutboxDispatcher`、`PharmacyOutboxRetryScheduler`、`PrescriptionServiceClient` 及事务提交后派发；处方新增内部接口消费 `PharmacyReturnCompletedEvent` 幂等回写退药终态 |
| `79eae53` | P0-18 | 禁止 `updateInventory`/`applyInventory` 在 `lockedQuantity > 0` 时直写停用；新增按 `drugId` 升序悲观锁（`PESSIMISTIC_WRITE`）与原子条件 SQL `consumeLockedStock`，移除 `Math.max(0, ...)` 吞负库存 |
| `f7992e7` | P0-12 | `StaffController.disable` 补 `@Valid`/`@NotBlank`；新增 `StaffAccountBindingStateWriter`（`REQUIRES_NEW`）落库建号失败态并执行 auth 侧孤儿账号停用补偿 |
| `30403a1` | P0-19、P0-04、P0-06 | 移除前端硬编码伪造紧急联系人；禁止匿名调用凭 `sessionId` 回读/接管预问诊会话（403）；Kingbase 演示服务读接口同步校验 `X-Demo-Token` |
| `8316797` | P1-25 | AI 场景调用与流式创建增加按角色白名单校验（`SCENARIO_ROLE_WHITELIST`）；Prompt 模板读取与知识库接口增加 `ADMIN`/`ROOT` 鉴权；`BusinessAiStreamController` 补 `@Valid` |
| `3b78f31` | P1-26 | `newCachedThreadPool` 替换为有界 `ThreadPoolExecutor` + `@PreDestroy` 关闭；取消流式会话时 `Future.cancel(true)` 中断上游；SSE 断连即停 DB 轮询；`streamAccessToken` 增加 15 分钟 TTL |
| `f4f3310` | P1-28 | 新增 `notification V9_2_0__notification_delivery_unique_topic.sql` 唯一约束与并发已读幂等重试；WS `PONG` 与 `push` 统一走 `sendText` 写锁；WS 推送移入 `AfterCommitExecutor` |
| `d9ca625` | P2-19、P3-7（文案） | 网关新增 `OpenApiExposureFilter` 与 `cloudclinic.openapi.enabled`（默认 `false`），关闭态直接 404 拦截 `/doc.html`、`/swagger-ui/**`、`/v3/api-docs/**`；14 个微服务配置 `OPENAPI_ENABLED:false` 与 `paths-to-exclude: [/api/internal/**]`；修正 5 处复制粘贴的 `Knife4jConfig` 描述 |
| `313fab3` | P2-10 | 后端 Dockerfile 改非 root `appuser` + `exec java`；前端改 `nginxinc/nginx-unprivileged:1.27-alpine`（8080 端口）；根 Compose 前端默认绑定 `127.0.0.1` 并补 `healthcheck`；15 个后端服务全量补齐 `/actuator/health` `healthcheck` |
| `1a7c2aa` | P2-13、P2-14 | 处方单价与收费/退费 DTO 补 `@Digits(integer=10, fraction=2)` 及 `@Size`；行金额与总金额统一 `HALF_UP` 2 位小数防漂移；新增 4 份 `V9_2_0__*.sql` 扩宽 `item_name(256)`、`content_json(TEXT)`、`report_content(TEXT)`、`chief_complaint(2000)` |
| `07ad8a5` | P3-2、P3-3、P3-4、P3-7 | 修正 `README.md` 失效路径与 Maven 命令；清理跟踪的 `_safearea_verify.mjs` 与 `local.properties` 并修正 `.gitignore`；删除 11 个僵尸 Pinia Store；修正 `PatientClientProperties` 默认端口 `8104→8103` 并为 `medical-tech`/`treatment` 补齐 `MEDICAL_RECORD_SERVICE_URL` |

### 14.1 覆盖变化

| 级别 | 总数 | 已修（前→后） | 部分（前→后） | 未修（前→后） |
| --- | :---: | :---: | :---: | :---: |
| P0 | 21 | 13 → **20** | 8 → **1** | 0 → **0** |
| P1 | 30 | 8 → **11** | 12 → 12 | 10 → **7** |
| P2 | 22 | 8 → **12** | 3 → 3 | 11 → **7** |
| P3 | 11 | 3 → **7** | 0 → **1** | 8 → **3** |
| 合计 | 84 | 32 → **50** | 28 → **17** | 24 → **17** |

### 14.2 全量验证结果

- **后端全量测试**：`mvn -f backend-services/pom.xml test` → **18/18 模块全部 `BUILD SUCCESS`**（后端单测文件数由 16 个提升至 **40 个**）。
- **前端构建**：`frontend/` 下 `npm run build` → **`✓ built in 3.67s`**。
- **Compose 校验**：根目录与 `backend-services/` 两份 `docker-compose.yml` 均通过 `docker compose config -q`。
- **新增迁移**：`notification V9_2_0__notification_delivery_unique_topic.sql`、`billing V9_2_0__widen_charge_item_name.sql`、`outpatient V9_2_0__widen_ai_suggestion_content.sql`、`medical-tech V9_2_0__widen_ai_report_content.sql`、`medical-record V9_2_0__widen_chief_complaint.sql`。
- **部署注意**：OpenAPI 文档现默认关闭，本地或演示需查看 `/doc.html` 时请设置 `OPENAPI_ENABLED=true`；前端容器默认仅绑定 `127.0.0.1:5173`，需对外暴露时可配置 `FRONTEND_BIND_ADDRESS=0.0.0.0`。

---

## 十五、技术栈升级与全链路真环境反“假绿”专项修复（`534c67b` → `07afe66`）

在完成基础修复后，项目进一步完成了 **Redis 7 缓存接入、SWT3 三大 AI Agent 两阶段闭环、4 项轻量高级技术栈升级**，并在 21 容器真实 MySQL 8 + Redis 7 + 真实 DeepSeek `deepseek-flash` 环境下开展全链路 0-Mock E2E 排雷，累计闭环以下真实缺陷与能力增强：

1. **Redis 7 缓存与高阶技术栈落地**（`c696259`、`cc34c8b`、`a8e6764`、`3a6bc4c`）：
   - 接入 Redis 7 覆盖验证码、账号版本校验与目录高频缓存；
   - 接入 Resilience4j `@CircuitBreaker` + `@RateLimiter` 与 Prometheus/Grafana 监控栈；
   - 新增 Python FastAPI + LangGraph 4 节点分诊侧车（`ai-langchain-sidecar/`）；
   - 新增 Spring AI 1.1.8 MCP Server（`/mcp` Streamable HTTP，4 个只读医疗工具）；
   - 新增管理员 Apache ECharts 5.6 AI 运营驾驶舱（`AiOpsDashboard.vue` + `/api/ai/ops/dashboard`）。
2. **真环境全栈联调揪出并修复的 7 处“假绿”缺陷**（`15d32c7`、`95295c7`、`7559275`、`07afe66`）：
   - **Docker 内网 Redis 端口泄漏**：`backend-services/docker-compose.yml` 拆分为 `${REDIS_INTERNAL_PORT:-6379}`，避免宿主机避让端口影响容器内网连接；
   - **Java `HttpClient` HTTP/2 `h2c` 导致侧车全量 422**：`LangChainSidecarClientConfig` 显式强制 `HttpClient.Version.HTTP_1_1`；
   - **Spring AI MCP `/mcp` `tools/call` 异步分发 500 断流**：`AiSecurityConfig` 放行 `DispatcherType.ASYNC` 与 `DispatcherType.ERROR`；
   - **门诊开立医嘱跨服务反序列化必炸 500**：`outpatient-service` 的 `CatalogServiceClient$MedicalItemSnapshot` 补充 `@JsonIgnoreProperties(ignoreUnknown = true)`；
   - **监控配置文件权限 0600 致容器重启**：修复 `monitoring/` 目录读权限，Prometheus 7/7 抓点 `up`、Grafana 正常加载大盘；
   - **异常映射与类型对齐**：`GlobalExceptionHandler` 新增 `MethodArgumentTypeMismatchException` → HTTP `400 VALIDATION_FAILED`；`frontend/src/types.ts` 将 `ScheduleItem.doctorStaffId` 调整为可选；
   - **测试补齐与 E2E 固化**：补齐 `ops-service`（30 条）与挂号/药房边界单测（21 条），新增 `scripts/e2e-business-verify.mjs`（23/23 全绿），支持 `DEEPSEEK_THINKING_ENABLED=false` 关闭 `deepseek-flash` 默认思考链。
