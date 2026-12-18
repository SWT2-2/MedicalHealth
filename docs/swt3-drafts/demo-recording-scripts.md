# SWT3 演示分镜脚本（T4-1 / T4-2 / T4-3 / T12）

> 目标：4 份视频分别 **< 5 分钟**、**< 50MB**，全部基于真实系统与真实数据，不使用前端静态假数据。
> 演示账号统一密码 `password`。录制前先按 `docs/swt3-drafts/manual-completion-checklist.md` 准备环境。

## 0. 通用准备（录制前 10 分钟）

| 项 | 操作 | 验收 |
| --- | --- | --- |
| 服务 | `docker compose up -d --build`，等待全部 healthy | `curl -fsS http://127.0.0.1:8080/actuator/health` |
| 前端 | 打开 `http://127.0.0.1:5173` | 登录页正常 |
| AI 模式 | 明确本次是 `SPRING_AI`（真实 Key）还是 `DEGRADED` | 响应 `data.mode` 与口播一致 |
| 演示账号 | `patient_demo`、`doctor_resp_demo`、`cashier_demo`、`pharmacy_demo`、`admin_demo` | 均可登录 |
| 就诊病例 | 选一个**无未完成检查/检验**的 `visitCaseId`，避免 T4-3 归档被阻塞 | `GET /api/outpatient/doctor/visit-overviews` |
| 数据清理 | 上一轮测试挂号已取消/处方已撤回；病历归档不可删，使用独立病例 | 页面无脏数据 |
| 录屏 | 1920×1080，30fps，关闭通知/微信；浏览器缩放 100% | 首帧含标题 |
| 声音 | 统一麦克风，语速平稳；关键 ID 放慢并指读 | 无爆音 |

**无阻断就诊路径（T12 建议）**

```text
患者登录 → 补全档案 → AI 预问诊（T4-1）→ 选号 → 确认挂号 → 支付挂号费
→ 医生队列接诊（WAITING → IN_CONSULTATION）→ 病历首页/初诊
→ AI 处方助手（T4-2）→ 确认处方（不支付，避免药房状态干扰）
→ AI 病历助手（T4-3）→ 确认归档（该病例不提前开检查/检验）
→ 门诊病历首页回读 recordNo/archiveNo → 药房/收费可选演示
```

若必须演示“归档阻塞续接”，单独准备一个开了检查的病例，并在视频中明确这是**设计中的安全阻断**，不是缺陷。

## 1. T4-1 AI 导诊（建议 4:30）

| 时间 | 画面 | 操作 | 口播要点 |
| --- | --- | --- | --- |
| 0:00-0:25 | 标题页 + 架构小图 | 显示 `T4-1 AI 导诊：对话 + Tool Calling 挂号` | 产品定位、三大助手、演示账号 |
| 0:25-0:50 | 登录页 | `patient_demo / password` 登录；展示患者门户 | 图形验证码是安全特性；登录后进入患者门户 |
| 0:50-1:20 | 患者档案 | 打开档案，展示已补全信息 | 真实患者 ID，后续数据链路以它为主键 |
| 1:20-2:10 | 患者门户 → AI 预问诊 | 输入动态主诉「最近三天活动后胸闷气短」；补充病程、过敏史 | 多轮对话；指出追问来自缺失信息 |
| 2:10-2:45 | AI 推荐结果 | 展开推荐科室、医生/号源、`toolCalls` 面板 | `listDepartments`/`listAvailableDoctorSchedules` 真实调用；`mode` 说明 |
| 2:45-3:30 | 选择号源 → 确认 | 选一个剩余号源，点击确认；展示待确认摘要 | 两阶段：先生成 pendingAction，再确认；`confirmationToken` 一次性 |
| 3:30-4:10 | 挂号成功 | 展示 `registrationNo`、费用、待支付状态；打开挂号详情 | 真实 `registrationId/registrationNo`；`createRegistration` 工具 |
| 4:10-4:30 | 审计收尾 | 展开 `toolCalls`，展示 `success/durationMs`；结束页 | 所有工具调用有审计、PII 已脱敏；下一步 T4-2 |

**录制注意**

- 不要手改前端返回；如某轮模型未调用工具，服务端会兜底并显示真实 trace，照实展示。
- 若 `mode=DEGRADED`，标题页与口播都要标注“确定性降级”。
- 需要展示“挂号成功后进入就诊”时，接 T12 联合视频，不要在 T4-1 单独视频里拖长支付流程。

## 2. T4-2 AI 处方助手（建议 4:40）

| 时间 | 画面 | 操作 | 口播要点 |
| --- | --- | --- | --- |
| 0:00-0:25 | 标题页 | `T4-2 AI 处方助手：分析 + 药品 + 保存/覆核` | 医生端定位 |
| 0:25-0:50 | 登录 | `doctor_resp_demo / password`；进入患者队列 | 医生只能操作本人接诊病例 |
| 0:50-1:20 | 患者队列 | 选择/接诊一个 `WAITING` 病例 | 真实 `visitCaseId`，患者/医生由病例反查 |
| 1:20-2:00 | 病历首页/初诊 | 展示主诉、诊断、过敏史 | AI 读取真实临床资料，不靠前端拼装 |
| 2:00-2:40 | 开立处方 → AI 处方助手 | 输入医生意图，点击生成草案 | `getVisitClinicalBundle`/`searchMedicines`/`checkDrugInteractions` |
| 2:40-3:20 | 草案与风险 | 展开药品、剂量、DDI/过敏提示、`riskLevel` | 规则引擎与模型风险取高者；DEGRADED 强制 HIGH |
| 3:20-4:10 | 医生调整 → 确认 | 调整剂量/数量；高风险时填写书面理由；点击确认 | 一次性 token；`items` 触发重算；`ai-save-draft→review→confirm` |
| 4:10-4:35 | 处方成功 | 展示 `prescriptionNo`、状态、AI 审核绑定 | 真实 `prescriptionId/prescriptionNo`；未支付可撤回 |
| 4:35-4:40 | 收尾 | 打开 `toolCalls`；结束页 | 安全写模型；下一步 T4-3 |

**无阻断技巧**

- 选择目录中有匹配药品的病例；若 `draftUnavailableReason=NO_CATALOG_MEDICINE_MATCHED`，换病例或先在管理端补药品，不要伪造处方行。
- 高风险续接是**正常流程**：第一段展示 `PRESCRIPTION_DRAFT_REQUIRES_OVERRIDE`，第二段填写理由后确认，正好展示安全性。

## 3. T4-3 AI 病历助手（建议 4:40）

| 时间 | 画面 | 操作 | 口播要点 |
| --- | --- | --- | --- |
| 0:00-0:25 | 标题页 | `T4-3 AI 病历助手：规则 + 八字段 + 归档` | 病历质控定位 |
| 0:25-0:50 | 登录/队列 | `doctor_resp_demo` 登录，进入患者队列 | 选择无未完成检查/检验的病例 |
| 0:50-1:20 | 病历首页 | 展示主诉、诊断、处方、检查结果 | AI 读取真实临床资料与本次处方 |
| 1:20-2:00 | AI 病历助手 | 选择 `OUTPATIENT_FIRST_VISIT`，生成草稿 | `resolveClinicalRule` 返回规则版本/必填字段/流程 |
| 2:00-2:40 | 八字段草稿 | 展示主诉/现病史/既往史/体格检查/辅助检查/治疗小结/诊断/医嘱，标出缺失项 | `missingFields` 来自规则，不是写死 |
| 2:40-3:20 | 医生修改 | 修改诊断/治疗意见；展示字段级覆盖 | 发送字段覆盖草稿，`null` 字段保留 |
| 3:20-4:10 | 确认归档 | 点击确认；展示 `recordNo/archiveNo`、归档状态 | `saveAndArchiveMedicalRecord`；归档后不可删除 |
| 4:10-4:35 | 门诊回读 | 打开病历首页，按 `archiveNo` 回读 | 三子系统数据打通：挂号→就诊→处方→病历 |
| 4:35-4:40 | 收尾 | 展示 `toolCalls` 与归档预检 | 安全阻断/续接说明；下一步 T12 |

**若演示归档阻塞**

1. 先展示 `MEDICAL_RECORD_SAVED_PENDING_ARCHIVE` 与 `blocking[]`（例如检查未完成）。
2. 说明这是安全设计：没有把未完成病历强行归档。
3. 用续接待办完成归档，展示 `savedNow=false`，证明没有重复保存。

## 4. T12 联合交付总览（建议 4:50）

| 时间 | 画面 | 操作 | 口播要点 |
| --- | --- | --- | --- |
| 0:00-0:30 | 标题页 | `CloudClinic 智慧门诊联合交付` | 三个子系统、联合团队、统一风格 |
| 0:30-0:55 | 架构图 | 网关 + 微服务 + AI + MySQL/Redis | 微服务边界、JWT、服务令牌 |
| 0:55-1:40 | 患者端 | `patient_demo` 登录 → 补档案 → AI 预问诊 → 选号 → 确认挂号 → 支付 | T4-1 真实 `registrationNo` |
| 1:40-2:20 | 医生端 | `doctor_resp_demo` 登录 → 队列接诊 → 病历首页 | 同一 `registrationId` 进入 `visitCaseId` |
| 2:20-3:10 | 处方 | AI 处方助手 → 风险提示 → 医生确认 | T4-2 真实 `prescriptionNo` + AI 审核 |
| 3:10-4:00 | 病历 | AI 病历助手 → 八字段 → 归档 | T4-3 真实 `recordNo/archiveNo` |
| 4:00-4:30 | 数据打通 | 同屏展示挂号单、处方、病历、归档号；打开审计面板 | 主键链路一一对应，不是拼接假数据 |
| 4:30-4:50 | 收尾 | 交付物清单、API 文档、性能/测试报告、成员贡献率 | 联合交付要求：数据打通、功能连贯、风格一致 |

**联合交付加分点**

- 由 2~3 个小团队代表同屏出镜，各自用 20 秒说明边界与接口。
- 展示 `docs/api/` 三份文档与 Knife4j `/doc.html`，证明接口契约明确。
- 展示 k6/WebRunner 性能汇总与冒烟脚本真实输出，不要只放 PPT。

## 5. 录制与压缩命令

### 5.1 录制建议

- OBS/系统录屏：1920×1080、30fps、H.264、码率 6~8 Mbps，音频 48kHz。
- 光标高亮、点击音效可选；关键 ID 用放大镜/标注框。
- 录制前清空浏览器通知；关闭弹窗；固定语言/时区。
- 每段单独录制，最后拼接；避免一次录 10 分钟再狂剪。

### 5.2 一次压制（推荐，速度快）

```bash
ffmpeg -y -i raw-T4-1.mp4 \
  -vf "scale=1920:-2,fps=30" \
  -c:v libx264 -preset slow -crf 26 -pix_fmt yuv420p \
  -c:a aac -b:a 96k -movflags +faststart \
  T4-1.mp4
ls -lh T4-1.mp4
ffprobe -v error -show_entries format=duration,size -of default=nw=1 T4-1.mp4
```

### 5.3 两遍压制（需要更小体积时）

```bash
ffmpeg -y -i raw-T4-1.mp4 -vf "scale=1600:-2,fps=30" -c:v libx264 \
  -b:v 1200k -pass 1 -an -f mp4 /dev/null
ffmpeg -y -i raw-T4-1.mp4 -vf "scale=1600:-2,fps=30" -c:v libx264 \
  -b:v 1200k -pass 2 -c:a aac -b:a 96k -movflags +faststart T4-1.mp4
```

### 5.4 超 50MB 的处理顺序

1. 裁剪静默/等待段（`-ss`/`-to` 或剪辑软件），保留真实操作与关键 ID。
2. 提高 CRF：`26 → 28 → 30`；分辨率降到 `1600×900`。
3. 降帧率到 25fps（仅当画面以静态表单为主）。
4. 不要为了压体积删掉 Tool Calling 审计、确认成功页、数据打通对比；这些是评分点。

### 5.5 交付命名

```text
deliverables/demo/T4-1-ai-triage.mp4
deliverables/demo/T4-2-prescription-assistant.mp4
deliverables/demo/T4-3-medical-record-assistant.mp4
deliverables/demo/T12-joint-delivery.mp4
```

> `deliverables/` 已被源码打包脚本排除；视频单独提交，不放入源码包。

## 6. 口播禁用词与真实性质检

- 不要说“系统自动写入数据库/跳过审核”：所有写操作都要经过 `pendingAction + confirmationToken`。
- 不要说“AI 直接决定诊断/处方”：最终由医生确认，AI 仅提供辅助建议。
- 不要说“性能数据是估算”：报告中的 TPS/P95/P99 必须来自实测截图。
- 不要展示 `.env`、API Key、真实患者手机号/身份证；必要时用演示数据。
- 若演示失败：保留失败画面并说明 409/403 的安全含义，比“重录造假”更可信；但正式提交版应剪掉冗长排障。