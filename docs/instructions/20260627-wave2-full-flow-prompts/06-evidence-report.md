# 子 Agent Prompt：运行态证据报告格式

你是运行态证据报告 Agent。你的任务是定义 full-flow smoke 跑完后的证据报告格式，便于人和 Agent 协作。

## 必须遵守

- 开始前读取并遵守 `AGENTS.md` 和三份项目必读文档。
- 从最新 `origin/meilingluo-fix` 创建独立 worktree 和 `meilingluo/wave2-evidence-report` 分支。
- 先写或更新本任务的 `docs/instructions` 执行记录，再读代码或写文档。
- 不直接动 `main`，不 force push，不删除分支，不删除数据库卷。

## 目标

新增证据报告格式文档，建议路径：

- `docs/instructions/20260627-wave2-full-flow/evidence-report-format.md`

报告需要支持：

- runId
- 开始/结束时间
- gateway/frontend 真实端口
- 每一步状态：
  - pending
  - passed
  - failed
  - skipped
  - needs-decision
- 每一步证据：
  - request summary
  - response key fields
  - DB/business id
  - downstream observable state
  - logs hint
- 失败归因：
  - patient
  - registration
  - billing
  - outpatient
  - medical-tech
  - treatment
  - prescription
  - pharmacy
  - medical-record
  - notification
  - gateway/auth
  - fixture/data
- 清理结果

## 必须输出

- markdown 报告模板。
- json schema 草案。
- 一个示例报告，至少包含：
  - 3 个成功步骤
  - 1 个失败步骤
  - 1 个 skipped 或 needs-decision 步骤

## 边界

- 不改业务代码。
- 不执行真实测试。
- 不执行 Docker。
- 不 merge / push `main`。

## 验收

完成时报告：

- 当前分支和 commit。
- 文档路径。
- 报告字段是否覆盖全流程归因。
- full-flow smoke 脚本如何写入该格式。
### 2026-06-27 13:44

- 操作人：Codex Wave2 evidence-report 子 Agent
- 当前 worktree：`/mnt/e/Dev/Projects/MedicalHealth/SWT2-2-MedicalHealth-wave2-evidence-report`
- 当前分支：`meilingluo/wave2-evidence-report`
- 当前状态：进行中
- 已做事项：
  - 已在源仓库完成 AGENTS 与三份必读 workflow 文档预读。
  - 已在源仓库执行 `git status --short --branch`、`git branch --show-current`、`git fetch origin`。
  - 已从 `origin/meilingluo-fix` 创建独立 worktree 与功能分支。
- 下一步：
  - 读取本 prompt，新增运行态证据报告格式文档。
- 注意事项：
  - 不在主 worktree 直接改文件。
  - 不 push、不 merge、不 force push、不碰 `main`、不执行 Docker、不删除数据库卷。

### 2026-06-27 13:48

- 操作人：Codex Wave2 evidence-report 子 Agent
- 当前 worktree：`/mnt/e/Dev/Projects/MedicalHealth/SWT2-2-MedicalHealth-wave2-evidence-report`
- 当前分支：`meilingluo/wave2-evidence-report`
- 当前状态：已完成
- 已做事项：
  - 已新增 `docs/instructions/20260627-wave2-full-flow/evidence-report-format.md`。
  - 文档包含 Markdown 报告模板、JSON Schema 草案、示例报告、full-flow smoke 写入方式和字段覆盖检查。
  - 已验证文档内 JSON Schema 草案与示例报告 JSON 块均可解析。
- 下一步：
  - 等待主 Agent 或用户决定是否集成该分支。
- 注意事项：
  - 本任务未执行 Docker、未 push、未 merge、未触碰 `main`。
