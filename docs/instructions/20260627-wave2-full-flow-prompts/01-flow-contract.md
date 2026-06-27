# 子 Agent Prompt：全流程契约表

你是全流程业务契约 Agent。你的任务是定义“什么叫全流程打通”，并把患者到归档的主链路拆成可验收步骤。

## 必须遵守

- 开始前读取并遵守 `AGENTS.md` 和三份项目必读文档。
- 从最新 `origin/meilingluo-fix` 创建独立 worktree 和 `meilingluo/wave2-flow-contract` 分支。
- 先写或更新本任务的 `docs/instructions` 执行记录，再读代码或写文档。
- 不直接动 `main`，不 force push，不删除分支，不删除数据库卷。

## 目标

新增一份全流程契约文档，建议路径：

- `docs/instructions/20260627-wave2-full-flow/flow-contract.md`

必须覆盖：

1. 患者注册/登录
2. AI 预问诊/分诊
3. 排班推荐
4. 挂号
5. 挂号缴费
6. 候诊/叫号/接诊
7. 病历首页
8. 诊断
9. 检查/检验/处置医嘱
10. 医嘱缴费
11. 检查/检验/处置执行
12. 结果回流医生端
13. 处方开立、AI 审核、医生确认
14. 处方缴费
15. 药房发药
16. 病案归档
17. 患者端可见电子病历和通知

每一步必须写清：

- 操作角色
- 页面入口
- API / 后端服务
- 前置状态
- 生成的后端事实
- 下游可观察状态
- 验收证据
- 可接受的 fixture 入口
- 不能接受的假成功方式

## 边界

- 允许修改文档。
- 不修业务代码。
- 不写测试脚本。
- 不改数据库 migration。
- 不执行 Docker。

## 已知必须标出的缺口

- 患者只读队列查询。
- registration 已支付退号退款终态推进。
- notification-service 是否消费通用 `CaseArchivedEvent`。
- pharmacy 发药/退药确认风险。

## 验收

完成时报告：

- 当前分支和 commit。
- 文档路径。
- 主链路步骤数。
- 哪些步骤必须真实端到端。
- 哪些步骤可以用 fixture 进入。
- 哪些问题需要主 Agent 或用户决策。

## 执行记录

### 2026-06-27 13:44

- 操作人：Codex Wave2 子 Agent：全流程业务契约
- 当前 worktree：`/mnt/e/Dev/Projects/MedicalHealth/SWT2-2-MedicalHealth-wave2-flow-contract`
- 当前分支：`meilingluo/wave2-flow-contract`
- 当前状态：进行中
- 已做事项：
  - 已按要求读取 `AGENTS.md`、Docker runbook、instructions 编写规范、个人开发管理规范。
  - 已在源仓库执行 `git status --short --branch`、`git branch --show-current`、`git fetch origin`。
  - 已从 `origin/meilingluo-fix` 创建独立 worktree 和分支。
- 下一步：
  - 读取本 prompt 与相关现有文档。
  - 仅新增 `docs/instructions/20260627-wave2-full-flow/flow-contract.md`。
- 注意事项：
  - 不修业务代码，不写测试脚本，不改 migration。
  - 不执行 Docker，不 push，不 merge，不 force push，不触碰 `main`。

### 2026-06-27 14:00

- 操作人：Codex Wave2 子 Agent：全流程业务契约
- 当前分支：`meilingluo/wave2-flow-contract`
- 当前状态：已完成
- 已做事项：
  - 已新增 `docs/instructions/20260627-wave2-full-flow/flow-contract.md`。
  - 已覆盖 17 个患者到归档主链路步骤，并逐步标明角色、页面、API/服务、前置状态、后端事实、下游状态、验收证据、fixture 入口和假成功禁区。
  - 已标出患者只读队列查询、已支付退号退款终态、`CaseArchivedEvent` 通知消费、药房发药/退药确认风险等需主 Agent/用户决策项。
- 验证命令：
  - `git diff --check`
  - `rg -n "<<<<<<<|=======|>>>>>>>" docs/instructions/20260627-wave2-full-flow docs/instructions/20260627-wave2-full-flow-prompts/01-flow-contract.md`
  - `rg -n "^\\| [0-9]+ \\|" docs/instructions/20260627-wave2-full-flow/flow-contract.md`
- 注意事项：
  - 未执行 Docker、未写测试脚本、未修改业务代码或 migration。
