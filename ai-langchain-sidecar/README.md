# CloudClinic Python LangGraph AI Sidecar

独立的 Python 异构 AI 编排侧车服务，基于 **FastAPI + Uvicorn + LangChain + LangGraph + Pydantic v2**，为 `ai-service` 提供**导诊**与**处方安全审核**两条 4 节点临床状态图编排能力。

## 1. 导诊 4 节点状态图 (`POST /v1/langchain/triage-graph`)

```text
collect_intent -> symptom_analyze -> dept_route -> safety_check -> END
```

- `collect_intent`：清洗主诉与现病史并识别就诊意图；
- `symptom_analyze`：提取正向症状关键词（支持中文否定词过滤，如“无发热/否认胸痛”不误判），配置 `DEEPSEEK_API_KEY` 时调用 DeepSeek 生成补充导诊提示（`mode=LLM`），否则自动降级为确定性规则（`mode=DETERMINISTIC`）；
- `dept_route`：按主诉/既往史加权推荐门诊科室（支持儿童关键词自动路由儿科）；
- `safety_check`：红旗急诊症状强制升级至 `急诊科`（不可被大模型覆盖），并输出追问问题、摘要与 4 节点 `graphTrace`。

## 2. 处方安全 4 节点状态图 (`POST /v1/langchain/prescription-graph`)

```text
collect_context -> ddi_allergy_screen -> dosage_llm_review -> risk_gate -> END
```

- `collect_context`：清洗诊断、医生意图、过敏史、既往史与处方草案清单（空草案亦可正常走完 4 节点）；
- `ddi_allergy_screen`：基于分句级临床过敏否定词解析器（`clinical_text.py`，“不排除/未排除青霉素过敏”按保守原则判阳性，“无药物过敏史/否认有青霉素过敏”判阴性）执行 DDI 相互作用、过敏交叉反应、重复用药与超量筛查；
- `dosage_llm_review`：内置 2.8s 节点硬超时预算（`PRESCRIPTION_LLM_TIMEOUT_SECONDS`），调用 DeepSeek 生成用药合理性提示与患者用药指导；无 Key 时 `status=OK`，失败或超时自动降级 `status=DEGRADED`；
- `risk_gate`：强制高危门禁（确定性高危风险不可被大模型降级），输出 `riskLevel`、`riskFlags`、`ddiAlerts`、`allergyAlerts`、`counselingPoints` 与 4 节点 `graphTrace`。

## 接口说明

- `GET /health`：返回 `{"status": "UP", "engine": "langgraph", "llmEnabled": true|false}`；
- `POST /v1/langchain/triage-graph`：执行 4 节点导诊状态图；
- `POST /v1/langchain/prescription-graph`：执行 4 节点处方安全状态图。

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
