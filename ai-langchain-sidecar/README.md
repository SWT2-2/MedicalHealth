# CloudClinic Python LangGraph Triage Sidecar

独立的 Python 异构 AI 编排侧车服务，基于 **FastAPI + Uvicorn + LangChain + LangGraph + Pydantic v2**，为 `ai-service` 提供 4 节点临床导诊状态图编排能力。

## 状态图流程

```text
collect_intent -> symptom_analyze -> dept_route -> safety_check -> END
```

- `collect_intent`：清洗主诉与现病史并识别就诊意图；
- `symptom_analyze`：提取正向症状关键词（支持中文否定词过滤，如“无发热/否认胸痛”不误判），配置 `DEEPSEEK_API_KEY` 时调用 DeepSeek 生成补充导诊提示（`mode=LLM`），否则自动降级为确定性规则（`mode=DETERMINISTIC`）；
- `dept_route`：按主诉/既往史加权推荐门诊科室（支持儿童关键词自动路由儿科）；
- `safety_check`：红旗急诊症状强制升级至 `急诊科`（不可被大模型覆盖），并输出追问问题、摘要与 4 节点 `graphTrace`。

## 接口说明

- `GET /health`：返回 `{"status": "UP", "engine": "langgraph", "llmEnabled": true|false}`；
- `POST /v1/langchain/triage-graph`：执行 4 节点状态图并返回 `recommendedDepartments`、`riskFlags`、`followUpQuestions`、`summary` 与 `graphTrace`。

## 环境变量

| 变量 | 说明 | 默认值 |
| :--- | :--- | :--- |
| `DEEPSEEK_API_KEY` | 可选；留空时运行确定性模式，不阻断服务 | 空 |
| `DEEPSEEK_MODEL` | DeepSeek 模型名 | `deepseek-chat` |
| `DEEPSEEK_BASE_URL` | OpenAI 兼容端点 | `https://api.deepseek.com` |
| `DEEPSEEK_THINKING_ENABLED` | 可选；设为 `false` 可关闭 `deepseek-flash` 默认思考链 | 空 |
| `DEEPSEEK_TIMEOUT_SECONDS` | LLM 单次调用超时秒数 | `5.0` |

## 启动与测试

```bash
# 随根目录 Docker Compose 启动
LANGCHAIN_SIDECAR_ENABLED=true docker compose --profile sidecar up -d --build

# 本地运行测试
pip install -r requirements.txt -r requirements-dev.txt
pytest -q tests
```
