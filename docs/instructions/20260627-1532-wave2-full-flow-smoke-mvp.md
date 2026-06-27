# Wave2 Full Flow Smoke MVP

## 元信息

- 创建时间：2026-06-27 15:32
- 创建者：Codex
- 当前 worktree：/mnt/e/Dev/Projects/MedicalHealth/swt2-2-medicalhealth-wave2-full-flow-smoke-mvp
- 当前分支：meilingluo/wave2-full-flow-smoke-mvp
- 目标集成分支：meilingluo-fix
- 禁止触碰分支：main
- 关联任务：开始 Wave2 正式开发 MVP，基于 prep 产物和现有 harness/smoke 设计真实跑通 MVP 链路并输出 evidence report。

## 任务目标

- 使用 `agent-harness-v2 fullFlow` 完成静态/半静态预检。
- 新增 `tools/full-flow-smoke/` runtime smoke MVP 脚手架。
- 覆盖真实 gateway/frontend 端口记录、gateway health/reachability、患者注册或复用登录、triage 状态记录、排班查询、挂号创建、挂号账单查询和支付、队列叫号/接诊、registrationId 查询 visitCaseId。
- 按 `docs/instructions/20260627-wave2-full-flow/evidence-report-format.md` 输出 JSON 和 Markdown evidence report。
- runtime smoke 暴露 MVP 链路问题时，在本分支做最小必要修复，并反复验证。

## 开发边界

- 允许修改：
  - `tools/full-flow-smoke/`
  - `tools/agent-harness-v2/` 中与 fullFlow smoke 接入直接相关的最小必要内容
  - MVP 链路所需的前端协议/调用/刷新问题
  - MVP 链路所需的后端 API 缺口、事件链断点、seed/readiness 或受控 test-only fixture/internal API
  - `docs/instructions/` 本任务记录和 evidence 相关输出说明
- 禁止修改：
  - `main` 分支
  - 与本轮 MVP 链路无关的业务模块
  - 完整医嘱、处方、药房、归档实现
  - 数据库卷删除或 `docker compose down -v`
- 不确定时先记录为 `skipped` 或 `needs-decision`，不使用 mock、静态数据或前端本地状态伪造后端事实。

## Git 规则

- 从 `origin/meilingluo-fix` 创建并使用 `meilingluo/wave2-full-flow-smoke-mvp`。
- 不 push `main`。
- 不 merge 到 `main`。
- 未经用户确认，不 merge 回 `meilingluo-fix`。
- 禁止 force push。
- 收尾前说明未提交改动是否为 0。

## 预期提交拆分

- `docs(wave2): record full flow smoke mvp instructions`：记录本轮任务 instructions。
- `feat(smoke): add wave2 full flow runtime mvp`：新增 runtime smoke MVP 脚手架、报告输出和最小 CLI/dry-run 验证。
- 如 runtime smoke 暴露真实链路缺口，再按前端、后端、fixture/readiness 的独立逻辑边界追加最小修复提交。

## Docker / 测试规则

- 只启动或重建必要服务，优先 targeted rebuild。
- 不删除数据库卷。
- 不执行 `docker compose down -v`。
- 运行 Docker 前按 `docs/docker-build-runbook-for-agents.md` 通过 Windows `docker.cmd` 检查 Docker 和实际端口。
- 本次预期验证命令：
  - `node tools/agent-harness-v2/src/cli.mjs list`
  - `node tools/agent-harness-v2/src/cli.mjs verify --module fullFlow --skip-build`
  - `node --check tools/full-flow-smoke/src/**/*.mjs`
  - 如新增 `package.json`，运行对应 `npm install` / `npm test` 或最小 CLI dry-run
  - 如修改前端源码，运行 frontend build
  - 如修改后端代码，运行相关 Maven targeted test
  - 如运行真实 runtime smoke，先确认 Docker 可达和 Compose 实际端口

## Agent 分工提示词

无。

## 执行记录

### 2026-06-27 15:32

- 操作人：Codex
- 当前分支：meilingluo/wave2-full-flow-smoke-mvp
- 当前状态：进行中
- 已做事项：
  - 已读取 `AGENTS.md`、Docker runbook、instructions 编写规范、Meilingluo 开发管理规范。
  - 已在原 worktree 执行 `git status --short --branch`、`git branch --show-current`、`git fetch origin`。
  - 已从 `origin/meilingluo-fix` 创建 worktree 和功能分支。
- 下一步：
  - 读取 Wave2 prep 产物和 harness 代码。
  - 运行 `agent-harness-v2 fullFlow` 静态/半静态预检。
- 注意事项：
  - 不伪造成功；缺 fixture/API 时记录 `skipped` 或 `needs-decision`。

### 2026-06-27 15:44

- 操作人：Codex
- 当前分支：meilingluo/wave2-full-flow-smoke-mvp
- 当前状态：MVP runtime smoke 已真实跑通，triage optional skipped
- 已做事项：
  - 已运行 `node tools/agent-harness-v2/src/cli.mjs list`。
  - 已运行 `node tools/agent-harness-v2/src/cli.mjs verify --module fullFlow --skip-build`，结果为 0 fail、5 warn、3 pass。
  - 已新增 `tools/full-flow-smoke/` runtime smoke MVP 脚手架。
  - 已按 Docker runbook 使用 Windows `docker.cmd` 验证 Docker 可达、Compose config 可渲染，并启动本 worktree Compose 项目。
  - 已确认实际端口：gateway `http://localhost:18080`，frontend `http://localhost:15173`。
  - 已运行真实 MVP smoke：`node tools/full-flow-smoke/src/cli.mjs --mode mvp --gateway http://localhost:18080 --frontend http://localhost:15173 --report-dir reports/full-flow-smoke --triage optional --compose-project swt2-2-medicalhealth-wave2-full-flow-smoke-mvp`。
  - 最新 evidence report：`reports/full-flow-smoke/wave2-full-flow-20260627-154411-e440bc.evidence.json` 和 `.md`。
- 修复记录：
  - smoke fixture 身份证号改为合法 18 位居民身份证号校验码生成，避免 patient-service 格式校验失败。
  - smoke 登录流程改为读取真实 `/api/auth/captcha` SVG challenge 并提交 `captchaId/captcha`，适配登录验证码契约。
  - 患者自助挂号 payload 移除 `patientId`，由 patient token 解析患者身份，避免触发 cashier/admin 权限分支。
- 验证结果：
  - MVP smoke 总体 `passed`。
  - 通过步骤：gateway health、患者注册登录、排班查询、创建挂号、查询并支付挂号账单、队列叫号/接诊、按 registrationId 查询 visitCaseId。
  - 跳过步骤：triage optional，HTTP 400 validation failed，未使用 mock 或本地状态替代。
- 下一步：
  - 如要将 triage 变为必过，需要补稳定 triage payload 或受控 fixture/internal API。
  - Extended flow 可继续扩展医嘱、执行、处方、药房和归档。
- 注意事项：
  - 本轮未执行 `docker compose down -v`，未删除数据库卷，未合并回 `meilingluo-fix`。

### 2026-06-27 15:55

- 操作人：Codex
- 当前分支：meilingluo/wave2-full-flow-smoke-mvp
- 当前状态：继续开发
- 已做事项：
  - 已按仓库规则重新读取 AGENTS 和三份 required docs。
  - 已重新执行 `git status --short --branch`、`git branch --show-current`、`git fetch origin`。
- 本次目标：
  - 让 MVP 中 triage 从 optional skipped 变成真实 passed。
  - 继续保持不 mock pass、不用前端本地状态伪造后端事实。
  - 为进入 extended flow 准备脚手架入口或执行计划。
- 预期提交拆分：
  - `fix(smoke): make triage a real mvp step`：修正 smoke triage 编排和 evidence。
  - 如发现真实后端 triage/API 契约缺口，再按最小业务修复单独提交。
- 下一步：
  - 定位 `/api/triage/consult` validation failed 的字段契约。
  - 复跑 runtime smoke，要求 triage `passed` 或明确记录后端缺口。

### 2026-06-27 15:59

- 操作人：Codex
- 当前分支：meilingluo/wave2-full-flow-smoke-mvp
- 当前状态：MVP 全部步骤 passed，已准备 extended dry-run 计划入口
- 已做事项：
  - 修正 triage payload，按 `TriageConsultRequest` 只提交 `chiefComplaint`、`symptomDescription`、`medicalHistory`、`visitPurpose`，不再提交无契约字段。
  - 将 triage 结果中的 `sessionId` 记录为 `preConsultationSessionId` 并传入后续挂号创建，使预问诊和挂号形成真实绑定。
  - 新增 `--mode extended --dry-run` 计划入口，列出初诊/诊断、医嘱确认、医嘱缴费、医技执行、处置执行、医生结果回流的待实现步骤。
  - `--mode extended` 非 dry-run 会显式失败，避免未实现 runtime steps 被误报为成功。
- 验证结果：
  - `node tools/full-flow-smoke/src/cli.mjs --mode mvp --gateway http://localhost:18080 --frontend http://localhost:15173 --report-dir reports/full-flow-smoke --triage required --compose-project swt2-2-medicalhealth-wave2-full-flow-smoke-mvp` 通过。
  - 最新 MVP evidence：`reports/full-flow-smoke/wave2-full-flow-20260627-155848-fd3d8e.evidence.json` 和 `.md`，8 passed / 0 failed / 0 skipped / 0 needs-decision。
  - Extended dry-run evidence：`reports/full-flow-smoke/wave2-full-flow-20260627-155834-411380.evidence.json` 和 `.md`，用于下一阶段实现清单。
- 下一步：
  - 进入 extended runtime 实现前，先确认使用现有公开 API 还是新增受控 test-only fixture/internal API 来稳定构造医嘱和执行任务。
  - Extended 第一段建议从医生保存初诊/诊断、确认一个检查/检验或处置医嘱开始。

### 2026-06-27 16:10

- 操作人：Codex
- 当前分支：meilingluo/wave2-full-flow-smoke-mvp
- 当前状态：开始 Extended-A
- 已做事项：
  - 已重新执行 `git status --short --branch`、`git branch --show-current`、`git fetch origin`。
  - 用户要求后续 E2E 串行开发期间提高提交粒度，避免把整个阶段或整个 E2E 压成一次大提交。
- 本次目标：
  - 基于已通过的 MVP 链路继续实现 Extended-A：`visitCaseId -> 初诊 -> 诊断 -> 医嘱确认 -> 医嘱账单可查`。
  - 优先使用现有公开 API，不直接 SQL 写终态，不新增未受控 fixture。
- 预期提交拆分：
  - `docs(wave2): record extended-a execution plan`：记录 Extended-A 目标、边界和提交策略。
  - `feat(smoke): add extended-a diagnosis and order steps`：新增 Extended-A smoke 步骤和报告证据。
  - 如发现业务接口缺口，再按模块最小修复单独提交。
- 下一步：
  - 读取 outpatient、catalog medical-items、billing 相关 DTO 和 API。
  - 先实现只覆盖初诊/诊断/一个医嘱确认/账单查询的最小闭环。

### 2026-06-27 16:20

- 操作人：Codex
- 当前分支：meilingluo/wave2-full-flow-smoke-mvp
- 当前状态：Extended-A 已真实跑通
- 已发现问题：
  - Extended-A 初版从 catalog `EXAMINATION` 列表直接选第一个项目，真实运行选中了 CT 类检查。
  - outpatient-service 对普通感冒/急性鼻咽炎场景有业务校验：无红旗征象说明时不能直接确认 CT 检查。
  - 这是 smoke fixture 选择不合理，不是后端故障。
- 修复记录：
  - `tools/full-flow-smoke/src/steps/extendedA.mjs` 改为按业务低风险顺序选择医技项目：优先 `LAB_TEST`，再低风险 `EXAMINATION`，再 `TREATMENT`。
  - 过滤 CT、MRI、增强、造影等高风险检查项。
  - 失败 evidence 中补充已获得的业务 ID，避免后续排障缺少上下文。
- 验证结果：
  - `npm --prefix tools/full-flow-smoke run check` 通过。
  - `node tools/full-flow-smoke/src/cli.mjs --mode extended --gateway http://localhost:18080 --frontend http://localhost:15173 --report-dir reports/full-flow-smoke --triage required --compose-project swt2-2-medicalhealth-wave2-full-flow-smoke-mvp` 通过。
  - 最新 Extended-A evidence：`reports/full-flow-smoke/wave2-full-flow-20260627-162009-8c5283.evidence.json` 和 `.md`。
  - 报告 source：commit `12a451a`，dirty `false`。
  - 总计：13 passed / 0 failed / 0 skipped / 0 needs-decision。
- 已覆盖步骤：
  - MVP：gateway health、患者注册登录、triage、排班查询、创建挂号、挂号账单支付、队列叫号/接诊、按 registrationId 查询 visitCaseId。
  - Extended-A：医生登录、保存初诊、保存诊断、确认一个 `LAB_TEST` 医技医嘱、患者侧查询医嘱账单。
- 下一步：
  - Extended-B 建议继续从医嘱账单支付、医技执行任务生成/查询、医技结果回传、医生侧查看结果开始。
  - 若公开 API 不足，按最小范围新增受控 test-only fixture/internal API，并在 evidence 中标记真实后端事实来源。

### 2026-06-27 16:25

- 操作人：Codex
- 当前分支：meilingluo/wave2-full-flow-smoke-mvp
- 当前状态：开始 Extended-B
- 已做事项：
  - 已重新执行 `git status --short --branch`、`git branch --show-current`、`git fetch origin`。
  - 当前工作区 clean，分支 ahead `origin/meilingluo-fix` 6 commits。
- 本次目标：
  - 基于 Extended-A 已产生的医技医嘱账单，继续覆盖医嘱账单支付、医技执行任务查询/执行、结果回传、医生侧查看结果。
  - 优先使用现有公开 API；如果执行任务生成或结果回流缺少公开入口，明确输出 skipped 或 needs-decision。
- 边界：
  - 不实现完整处方、药房、归档。
  - 不直接写数据库终态，不用 mock 或静态数据冒充后端事实。
  - 不删除数据库卷，不执行 `docker compose down -v`。
- 预期提交拆分：
  - `docs(wave2): record extended-b execution plan`：记录 Extended-B 入口。
  - `feat(smoke): add extended-b medtech steps`：新增 Extended-B runtime 步骤。
  - 如暴露真实后端缺口，再按模块最小修复单独提交。

### 2026-06-27 16:30

- 操作人：Codex
- 当前分支：meilingluo/wave2-full-flow-smoke-mvp
- 当前状态：Extended-B 已真实跑通
- 已做事项：
  - 新增 Extended-B runtime smoke 步骤，`--mode extended` 现在从 MVP、Extended-A 跑到 Extended-B。
  - 使用真实 `LAB_DOCTOR` 账号执行 LAB_TEST 医技任务，不复用医生 token 操作医技接口。
  - 医嘱账单支付后，通过 billing outbox dispatcher 真实触发 medical-tech internal payment-succeeded 链路生成任务。
- 已覆盖步骤：
  - `S14_PAY_ORDER_BILL`：支付医嘱账单。
  - `S15_QUERY_MEDICAL_TECH_TASK`：查询 billing 事件生成的 medical-tech task。
  - `S16_COLLECT_SAMPLE`：LAB_TEST 样本采集。
  - `S17_ACCEPT_START_TASK`：医技任务接收并开始。
  - `S18_COMPLETE_TASK`：完成医技执行。
  - `S19_CONFIRM_FINAL_RESULT`：确认医技最终结果。
  - `S20_DOCTOR_QUERY_MEDTECH_RESULT`：医生按 visitCaseId 查询到最终医技结果。
- 验证结果：
  - `npm --prefix tools/full-flow-smoke run check` 通过。
  - `node tools/full-flow-smoke/src/cli.mjs --mode extended --gateway http://localhost:18080 --frontend http://localhost:15173 --report-dir reports/full-flow-smoke --triage required --compose-project swt2-2-medicalhealth-wave2-full-flow-smoke-mvp` 通过。
  - 最新 Extended-B evidence：`reports/full-flow-smoke/wave2-full-flow-20260627-162948-1d0dc1.evidence.json` 和 `.md`。
  - 报告 source：commit `b85d65e`，dirty `false`。
  - 总计：20 passed / 0 failed / 0 skipped / 0 needs-decision。
- 实际修复/实现：
  - smoke 工具新增 medical-tech 角色登录参数：`lab_doctor_demo`、`exam_doctor_demo`。
  - Extended-A 记录 `medicalOrderType` 和 itemName，供 Extended-B 按任务类型选择医技角色。
  - 新增 Extended-B 医技任务全生命周期 smoke。
- 当前遗留：
  - 本阶段未覆盖处方、药房、治疗处置和病历归档。
  - 本阶段未发现必须由用户决策的阻塞项。
- 下一步：
  - Extended-C 建议进入处方/药房最小链路，或先补 treatment execution；若目标是尽快完成 E2E 主干，建议优先做处方到药房，因为它更接近患者完整就医闭环。

### 2026-06-27 16:35

- 操作人：Codex
- 当前分支：meilingluo/wave2-full-flow-smoke-mvp
- 当前状态：开始 Extended-C
- 已做事项：
  - 已重新执行 `git status --short --branch`、`git branch --show-current`、`git fetch origin`。
  - 当前工作区 clean，分支 ahead `origin/meilingluo-fix` 9 commits。
- 本次目标：
  - 基于已完成的 MVP、Extended-A、Extended-B，继续覆盖处方/药房最小链路。
  - 优先路径：医生确认处方或处方医嘱、患者支付处方账单、药房生成发药任务、药师备药/发药、后端事实可查询。
- 边界：
  - 不做完整处方审方复杂规则，不做退药/退费，不做病历归档。
  - 不直接写数据库终态，不用 mock 或静态数据冒充后端事实。
  - 如果公开 API 或 fixture 不足，输出 skipped 或 needs-decision，并记录缺口。
- 预期提交拆分：
  - `docs(wave2): record extended-c execution plan`：记录 Extended-C 入口。
  - `feat(smoke): add extended-c prescription pharmacy steps`：新增处方/药房 runtime smoke。
  - 如暴露真实后端缺口，再按模块最小修复单独提交。

### 2026-06-27 22:54

- 操作人：Codex
- 当前分支：meilingluo/wave2-full-flow-smoke-mvp
- 当前状态：Extended-C 已真实跑通
- 环境记录：
  - Docker Desktop 一度不可用，`dockerDesktopLinuxEngine` 和 `docker_engine` pipe 均不存在，gateway 端口不可达。
  - 用户重新启动 Docker 与容器后，复查 Compose 项目正常。
  - 实际端口：gateway `http://localhost:18080`，frontend `http://localhost:15173`。
  - 本轮仅修改 smoke 工具，未重建业务容器，未清理数据库卷。
- 已覆盖步骤：
  - `S21_CREATE_PRESCRIPTION_DRAFT`：医生创建处方草稿，使用 catalog/pharmacy seed 中有库存的药品。
  - `S22_CREATE_PRESCRIPTION_AI_REVIEW`：医生创建低风险 AI 审核记录。
  - `S23_CONFIRM_PRESCRIPTION`：医生确认处方并生成处方收费单。
  - `S24_PAY_PRESCRIPTION_BILL`：患者支付处方收费单，处方读模型变为 `PAID`。
  - `S25_QUERY_DISPENSE_ORDER`：药房队列查询到由 `PrescriptionPaidEvent` 生成的待发药单。
  - `S26_PREPARE_DISPENSE`：药师备药，发药单进入 `PREPARED`。
  - `S27_COMPLETE_DISPENSE`：药师发药，发药单进入 `DISPENSED`。
  - `S28_PATIENT_QUERY_DISPENSE`：患者侧查询到已发药记录。
- 验证结果：
  - `npm --prefix tools/full-flow-smoke run check` 通过。
  - `node tools/full-flow-smoke/src/cli.mjs --mode extended --gateway http://localhost:18080 --frontend http://localhost:15173 --report-dir reports/full-flow-smoke --triage required --compose-project swt2-2-medicalhealth-wave2-full-flow-smoke-mvp` 通过。
  - 最新 Extended-C evidence：`reports/full-flow-smoke/wave2-full-flow-20260627-225352-5b3f45.evidence.json` 和 `.md`。
  - 报告 source：commit `e9698fc`，dirty `false`。
  - 总计：28 passed / 0 failed / 0 skipped / 0 needs-decision。
- 实际修复/实现：
  - smoke 工具新增 pharmacy 角色登录参数。
  - 新增 Extended-C 处方/药房 runtime smoke 步骤。
  - `--mode extended` 现在覆盖 MVP、Extended-A、Extended-B、Extended-C。
- 当前遗留：
  - 尚未覆盖 treatment execution。
  - 尚未覆盖 medical-record archive/checklist。
  - 尚未覆盖退费、退药、负向补偿链路。
- 下一步：
  - Extended-D 建议实现 treatment execution 最小链路：确认 TREATMENT 医嘱、支付处置账单、生成 treatment task、执行完成、医生/患者可见。
  - Extended-E 再进入 medical-record archive/readiness，把 registration、medical-tech、pharmacy、treatment 等完成事实纳入最终 E2E 闭环。

### 2026-06-27 22:58

- 操作人：Codex
- 当前分支：meilingluo/wave2-full-flow-smoke-mvp
- 当前状态：开始 Extended-D
- 已做事项：
  - 已重新执行 `git status --short --branch`、`git branch --show-current`、`git fetch origin`。
  - 当前工作区 clean，分支 ahead `origin/meilingluo-fix` 12 commits。
- 本次目标：
  - 基于已完成的 MVP、Extended-A、Extended-B、Extended-C，继续覆盖 treatment execution 最小链路。
  - 优先路径：医生确认 `TREATMENT` 医嘱、患者支付处置账单、billing 事件生成 treatment task、治疗执行人员完成处置、后端事实可查询。
- 边界：
  - 不做复杂治疗模板、退费、取消、负向补偿。
  - 不直接写数据库终态，不用 mock 或静态数据冒充后端事实。
  - 如果公开 API 或 fixture 不足，输出 skipped 或 needs-decision，并记录缺口。
- 预期提交拆分：
  - `docs(wave2): record extended-d execution plan`：记录 Extended-D 入口。
  - `feat(smoke): add extended-d treatment steps`：新增 treatment runtime smoke。
  - 如暴露真实后端缺口，再按模块最小修复单独提交。

### 2026-06-27 23:07

- 操作人：Codex
- 当前分支：meilingluo/wave2-full-flow-smoke-mvp
- 当前状态：Extended-D 已真实跑通
- 环境记录：
  - Compose 项目：`swt2-2-medicalhealth-wave2-full-flow-smoke-mvp`。
  - 实际端口：gateway `http://localhost:18080`，frontend `http://localhost:15173`。
  - 本轮仅修改 smoke 工具，未重建业务容器，未清理数据库卷。
- 已覆盖步骤：
  - `S29_CONFIRM_TREATMENT_ORDER`：医生确认 `TREATMENT` 医嘱，选择 catalog 启用项目 `门诊护理观察`。
  - `S30_PAY_TREATMENT_BILL`：患者支付处置收费单，billing 返回 payment record。
  - `S31_QUERY_TREATMENT_TASK`：治疗角色查询到 billing 事件生成的 treatment task。
  - `S32_ACCEPT_START_TREATMENT_TASK`：治疗角色接收并开始处置任务。
  - `S33_COMPLETE_TREATMENT_TASK`：治疗角色完成处置，任务进入 `COMPLETED`。
  - `S34_QUERY_COMPLETED_TREATMENT_FACTS`：后端查询到 completed task、execution record，患者侧也可见 completed task。
- 验证结果：
  - `npm --prefix tools/full-flow-smoke run check` 通过。
  - `node tools/full-flow-smoke/src/cli.mjs --mode extended --triage required --gateway http://localhost:18080 --frontend http://localhost:15173 --compose-project swt2-2-medicalhealth-wave2-full-flow-smoke-mvp` 通过。
  - 最新 Extended-D evidence：`reports/full-flow-smoke/wave2-full-flow-20260627-230430-0abc65.evidence.json` 和 `.md`。
  - 报告 source：commit `c3b5c0a`，dirty `false`。
  - 总计：34 passed / 0 failed / 0 skipped / 0 needs-decision。
- 实际修复/实现：
  - smoke 工具新增 treatment 角色登录参数。
  - 新增 Extended-D treatment runtime smoke 步骤。
  - `--mode extended` 现在覆盖 MVP、Extended-A、Extended-B、Extended-C、Extended-D。
- 当前遗留：
  - 尚未覆盖 medical-record archive/readiness。
  - 尚未覆盖退费、退药、取消、负向补偿链路。
  - dry-run extended 仍是计划/占位报告形态，不作为 runtime 成功证据。
- 下一步：
  - Extended-E 建议进入 medical-record archive/readiness：基于 registration、diagnosis、medical-tech final result、prescription/pharmacy dispense、treatment completed 等事实，验证病历归档前置条件与归档结果。

### 2026-06-27 23:10

- 操作人：Codex
- 当前分支：meilingluo/wave2-full-flow-smoke-mvp
- 当前状态：开始 Extended-E
- 已做事项：
  - 已重新执行 `git status --short --branch`、`git branch --show-current`、`git fetch origin`。
  - 当前工作区 clean，分支 ahead `origin/meilingluo-fix` 15 commits。
- 本次目标：
  - 基于已完成的 MVP、Extended-A、Extended-B、Extended-C、Extended-D，继续覆盖 medical-record archive/readiness 最小链路。
  - 优先路径：查询或生成病历归档 readiness/checklist，确认 registration、diagnosis、medical-tech final result、prescription/pharmacy dispense、treatment completed 等事实被后端识别，执行归档或记录 readiness 阻塞项。
- 边界：
  - 不做完整病历质控、复杂归档模板、人工复核闭环。
  - 不直接写数据库终态，不用 mock 或静态数据冒充后端事实。
  - 如果公开 API 或 fixture 不足，输出 skipped 或 needs-decision，并记录缺口。
- 预期提交拆分：
  - `docs(wave2): record extended-e execution plan`：记录 Extended-E 入口。
  - `feat(smoke): add extended-e medical record steps`：新增 medical-record runtime smoke。
  - 如暴露真实后端缺口，再按模块最小修复单独提交。

### 2026-06-27 23:13

- 操作人：Codex
- 当前分支：meilingluo/wave2-full-flow-smoke-mvp
- 当前状态：Extended-E 已真实跑通
- 环境记录：
  - Compose 项目：`swt2-2-medicalhealth-wave2-full-flow-smoke-mvp`。
  - 实际端口：gateway `http://localhost:18080`，frontend `http://localhost:15173`。
  - 本轮仅修改 smoke 工具，未重建业务容器，未清理数据库卷。
- 已覆盖步骤：
  - `S35_SAVE_MEDICAL_RECORD`：医生保存 confirmed medical record。
  - `S36_CHECK_CASE_ARCHIVE`：医生执行 case archive readiness check，后端返回 blocking=0、warning=0。
  - `S37_ARCHIVE_CASE`：医生执行 case archive，case archive 状态进入 `ARCHIVED`。
  - `S38_QUERY_ARCHIVED_MEDICAL_RECORD`：医生 detail 与患者 visitCase 查询均返回 `ARCHIVED` medical record。
- 验证结果：
  - `npm --prefix tools/full-flow-smoke run check` 通过。
  - `node tools/full-flow-smoke/src/cli.mjs --mode extended --triage required --gateway http://localhost:18080 --frontend http://localhost:15173 --compose-project swt2-2-medicalhealth-wave2-full-flow-smoke-mvp` 通过。
  - 最新 Extended-E evidence：`reports/full-flow-smoke/wave2-full-flow-20260627-230846-7c2c1a.evidence.json` 和 `.md`。
  - 报告 source：commit `393629e`，dirty `false`。
  - 总计：38 passed / 0 failed / 0 skipped / 0 needs-decision。
- 实际修复/实现：
  - 新增 Extended-E medical-record runtime smoke 步骤。
  - `--mode extended` 现在覆盖 MVP、Extended-A、Extended-B、Extended-C、Extended-D、Extended-E。
  - 验证了 billing、medical-tech、pharmacy、treatment 写入的 archive readiness 可以支持无阻塞归档。
- 当前遗留：
  - 尚未覆盖退费、退药、取消、负向补偿链路。
  - 尚未覆盖完整病历质控、人工复核、复杂 AI 草稿流。
  - dry-run extended 仍是计划/占位报告形态，不作为 runtime 成功证据。
- 下一步：
  - 当前主干 E2E 已形成从患者注册到病历归档的真实闭环。下一阶段建议进入 hardening：补 negative/compensation flow、fixture/internal API 稳定化、前端 Playwright E2E 与 CI 分层。

### 2026-06-27 23:20

- 操作人：Codex
- 当前分支：meilingluo/wave2-full-flow-smoke-mvp
- 当前状态：本环节收尾，暂停继续开发
- 已做事项：
  - 已重新执行 `git status --short --branch`、`git branch --show-current`、`git fetch origin`。
  - 当前工作区 clean，分支 ahead `origin/meilingluo-fix` 18 commits。
- 收尾结论：
  - 本分支已完成 backend/runtime contract smoke，从 MVP 扩展到 medical-tech、prescription/pharmacy、treatment、medical-record archive。
  - 最新 runtime evidence 为 `reports/full-flow-smoke/wave2-full-flow-20260627-230846-7c2c1a.evidence.json` 和 `.md`。
  - 最新完整 runtime smoke 总计：38 passed / 0 failed / 0 skipped / 0 needs-decision。
  - 该 evidence 证明后端服务 API、事件链、readiness 与归档闭环可用。
- 重要边界修正：
  - 本环节不能声明“前后端 E2E 已完成”。
  - 当前 smoke 主要通过 Node harness 直接调用 gateway API，尚未证明 frontend 页面、store、路由、组件状态刷新与后端 API 已真实接通。
  - 已完成产物应定位为 backend/runtime contract evidence，而不是 frontend integration evidence。
- 下一阶段建议：
  - 新开或继续本分支进入 `frontend-integration-e2e` 阶段。
  - 先审计 frontend 路由、API client、store 与关键页面，再用 Playwright/browser 真实访问 `http://localhost:15173`。
  - 按患者门户、医生工作站、医技、药房、治疗、病历归档页面逐步验证前后端链接。
  - 修复重点应放在前端协议/字段/状态枚举/刷新/入口缺失；只有前端确实需要而后端缺少 read API 时，才做最小后端补口。

### 2026-06-27 23:30

- 操作人：Codex
- 当前分支：meilingluo-fix
- 当前状态：已合并回个人集成分支并推送
- 已做事项：
  - 已在 `meilingluo-fix` worktree 重新执行 `git status --short --branch`、`git branch --show-current`、`git fetch origin`。
  - 确认本地 `meilingluo-fix` 与 `origin/meilingluo-fix` 同步后，执行 `git merge --ff-only meilingluo/wave2-full-flow-smoke-mvp`。
  - 执行 `npm --prefix tools/full-flow-smoke run check`，通过。
  - 执行 `git push origin meilingluo-fix`，已将本任务 19 个提交推送到远端 `meilingluo-fix`。
- 合并结果：
  - `meilingluo-fix` 当前包含 `meilingluo/wave2-full-flow-smoke-mvp` 的全部提交。
  - 最新收尾边界说明提交为 `866067b docs(wave2): clarify frontend e2e boundary`。
  - 本条记录用于完成 instructions 收尾追踪；提交后将再次推送 `meilingluo-fix`。
- 下一步：
  - 推送本条收尾记录。
  - 回收 feature worktree `../swt2-2-medicalhealth-wave2-full-flow-smoke-mvp`。
  - 删除已合并的本地功能分支 `meilingluo/wave2-full-flow-smoke-mvp`；不删除远端分支，除非用户另行明确要求。
