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
