#!/usr/bin/env python3
"""Generate the SWT3 T10 / T12 draft .docx deliverables from the official templates.

The generator intentionally depends only on the Python standard library:
  * the official template (``SWT3-1/T10/文档模板/模板.docx`` / ``SWT3-1/T12/文档模板/模板.docx``)
    is copied byte-for-byte, and
  * a generated OOXML block is inserted before the final ``w:sectPr`` of ``word/document.xml``.
This avoids mutating the official template and works even when ``python-docx`` is not installed.
When ``python-docx`` *is* installed the script reports it but keeps the deterministic stdlib path,
so the submitted draft is reproducible on any machine.

Generated content:
  * real functional test cases ``TN-F-001`` ... ``TN-F-020`` with the three AI subsystems,
  * a performance indicator table for the 10/30/50/100 VU gradient,
  * the T4-1 -> T4-2 -> T4-3 cross-subsystem data proof chain,
  * structured placeholder tables for member name / student id / contribution rate and
    for the real screenshots/videos that must be filled in manually.

Usage:
  python3 scripts/generate-swt3-docx.py --dry-run
  python3 scripts/generate-swt3-docx.py
  python3 scripts/generate-swt3-docx.py --out-dir /tmp/swt3-draft
"""

from __future__ import annotations

import argparse
import html
import importlib.util
import os
import sys
import tempfile
import zipfile
import xml.etree.ElementTree as ET
from pathlib import Path
from typing import Iterable, Sequence

SCRIPT_DIR = Path(__file__).resolve().parent
DEFAULT_ROOT = SCRIPT_DIR.parent
T10_TEMPLATE_REL = Path("SWT3-1/T10/文档模板/模板.docx")
T12_TEMPLATE_REL = Path("SWT3-1/T12/文档模板/模板.docx")
T10_OUTPUT_NAME = "T10-集成测试报告-草稿.docx"
T12_OUTPUT_NAME = "T12-交付说明书-草稿.docx"
T10_MARKER = "<!-- SWT3-T10-DRAFT-INJECTED -->"
T12_MARKER = "<!-- SWT3-T12-DRAFT-INJECTED -->"

W_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"

# ---------------------------------------------------------------------------
# Real project test cases
# ---------------------------------------------------------------------------

# (case id, subsystem, user story, precondition, steps, expected result)
FUNCTIONAL_CASES: list[tuple[str, str, str, str, str, str]] = [
    (
        "TN-F-001",
        "平台/认证",
        "US01 统一登录与角色切换",
        "MySQL/Redis/auth-service/api-gateway 已启动；已取图形验证码",
        "1) POST /api/auth/captcha 取 captchaId；2) POST /api/auth/login 使用 patient_demo/password 登录；"
        "3) GET /api/auth/me 校验 activeRole",
        "200 SUCCESS；返回 accessToken/refreshToken；/me 返回 PATIENT；错误验证码返回 400 CAPTCHA_INVALID",
    ),
    (
        "TN-F-002",
        "平台/患者",
        "US02 患者建档与资料补全",
        "patient_demo 已登录；患者档案存在",
        "1) GET /api/patient/info；2) 补全出生日期/证件号后重新查询",
        "200 SUCCESS；profileStatus 由 INCOMPLETE 变为 COMPLETE；缺项提示消失",
    ),
    (
        "TN-F-003",
        "T4-1 导诊",
        "US03 多轮症状采集与关键信息抽取",
        "patient_demo 已登录；AI_SERVICE 正常（SPRING_AI 或 DEGRADED）",
        "1) POST /api/ai/agent/triage/chat，message=动态主诉；2) 查看 structuredData.extractedInfo 与 followUpQuestions；"
        "3) 追加第二轮对话",
        "200 SUCCESS；scenario=TRIAGE_AGENT、stage=TRIAGE_CHAT；toolCalls 至少含成功 listDepartments；追问覆盖病程/伴随症状/过敏史",
    ),
    (
        "TN-F-004",
        "T4-1 导诊",
        "US04 真实科室与排班推荐",
        "catalog-service 有可用科室与号源",
        "1) chat 请求带 departmentId；2) 检查 availableSchedules 与 recommendedDepartments",
        "200 SUCCESS；toolCalls 含 listDepartments/listAvailableDoctorSchedules 且 success=true；号源字段含 scheduleId/doctorName/remainingQuota",
    ),
    (
        "TN-F-005",
        "T4-1 导诊",
        "US05 Tool Calling 确认挂号（两阶段）",
        "第二轮 chat 已返回 CREATE_REGISTRATION 待办；号源 remainingQuota>0",
        "1) POST /api/ai/agent/triage/confirm，带 pendingActionId/confirmationToken 与 Idempotency-Key；"
        "2) 检查 registrationId/registrationNo；3) 用同一 token 重放",
        "首次 200 SUCCESS、stage=TRIAGE_CONFIRMED、toolCalls 含 createRegistration；重放 409 STATE_CONFLICT（pending action already consumed）",
    ),
    (
        "TN-F-006",
        "T4-1 导诊",
        "US06 退号与号源释放",
        "TN-F-005 的挂号未就诊、未支付或可取消",
        "1) POST /api/registrations/{id}/cancel，带 Idempotency-Key 与 reason；2) 查询挂号状态与号源",
        "200 SUCCESS；registration.status=CANCELLED；对应 queue ticket 取消；号源释放",
    ),
    (
        "TN-F-007",
        "T4-2 处方",
        "US07 读取真实就诊临床资料",
        "doctor_resp_demo 已登录；存在其名下真实 visitCaseId",
        "1) POST /api/ai/agent/prescription/assist，传 visitCaseId；2) 检查 structuredData",
        "200 SUCCESS；stage=PRESCRIPTION_ASSIST；toolCalls 含成功 getVisitClinicalBundle；返回 diagnosisSummary/draftItems",
    ),
    (
        "TN-F-008",
        "T4-2 处方",
        "US08 药品知识库检索与推荐",
        "catalog-service 药品目录有与诊断匹配的药品",
        "1) assist 的 doctorIntent 传药品关键词；2) 检查 recommendedMedicines/draftItems",
        "200 SUCCESS；toolCalls 含 searchMedicines 且 success=true；推荐药品含真实 drugId/price；不编造目录外药品",
    ),
    (
        "TN-F-009",
        "T4-2 处方",
        "US09 DDI/过敏风险复核与高风险拦截",
        "visitCase 存在过敏史或可构造相互作用药品",
        "1) assist 检查 ddiFindings/allergyFindings/riskLevel；2) 高风险时不传 manualOverrideReason 直接 confirm",
        "风险等级为规则引擎与模型风险的较大者；DEGRADED 至少 HIGH；confirm 返回 200 stage=PRESCRIPTION_DRAFT_REQUIRES_OVERRIDE，并签发 CONFIRM_PRESCRIPTION_OVERRIDE",
    ),
    (
        "TN-F-010",
        "T4-2 处方",
        "US10 Tool Calling 保存/覆核处方",
        "Phase A 已返回 SAVE_PRESCRIPTION；医生已确认药品与剂量",
        "1) confirm 带 items 与（必要时）manualOverrideReason；2) 高风险续接待办再次 confirm；3) 检查处方状态",
        "200 SUCCESS、stage=PRESCRIPTION_CONFIRMED；toolCalls 含 ai-save-draft/ai-save-review/ai-confirm 且 success=true；返回 prescriptionId/prescriptionNo/confirmedAiReviewId",
    ),
    (
        "TN-F-011",
        "T4-2 处方",
        "US11 处方撤回（未支付）",
        "TN-F-010 的处方为 CONFIRMED 且未支付",
        "1) POST /api/prescriptions/{id}/withdraw，带 Idempotency-Key；2) 查询处方状态",
        "200 SUCCESS；status=WITHDRAWN；计费单取消；已支付处方返回 409 并提示退费流程",
    ),
    (
        "TN-F-012",
        "T4-3 病例",
        "US12 诊疗规则解析",
        "ai_clinical_rule 三种规则已 seed 且 enabled=true",
        "1) assist 传 clinicalRuleCode=OUTPATIENT_FIRST_VISIT；2) 再传 FOLLOW_UP_VISIT/CHRONIC_DISEASE_MANAGEMENT；3) 传不存在规则",
        "三种规则均返回 ruleCode/version/requiredFields/workflowSteps；不存在返回 404 clinical rule not found",
    ),
    (
        "TN-F-013",
        "T4-3 病例",
        "US13 八字段病历草稿生成",
        "doctor 名下有真实就诊与临床资料",
        "1) POST /api/ai/agent/medical-record/assist；2) 检查 medicalRecordContent/missingFields/archivePreview",
        "200 SUCCESS；stage=MEDICAL_RECORD_ASSIST；八字段 key 完整；missingFields 与规则一致；toolCalls 含 getVisitClinicalBundle/getVisitPrescriptions/previewArchiveReadiness",
    ),
    (
        "TN-F-014",
        "T4-3 病例",
        "US14 Tool Calling 保存并归档病历",
        "Phase A 已返回 SAVE_AND_ARCHIVE_RECORD；归档预检无阻塞",
        "1) confirm 带 content.diagnosis 调整；2) 检查 stage/recordNo/archiveNo；3) 用同一 token 重放",
        "200 SUCCESS、stage=MEDICAL_RECORD_ARCHIVED、archived=true；toolCalls 含 saveAndArchiveMedicalRecord；返回真实 recordNo/archiveNo；重放 409",
    ),
    (
        "TN-F-015",
        "T4-3 病例",
        "US15 归档阻塞续接",
        "就诊存在未完成检查/检验或病历首页未确认",
        "1) confirm；2) 若 stage=MEDICAL_RECORD_SAVED_PENDING_ARCHIVE，用 ARCHIVE_EXISTING_RECORD 续接待办再次 confirm",
        "首次返回 blocking 明细与 followUpPendingActionId；续接后 stage=MEDICAL_RECORD_ARCHIVED；savedNow=false，病历不重复保存",
    ),
    (
        "TN-F-016",
        "门诊/医技",
        "US16 检查检验申请与结果回传",
        "医生队列有 WAITING/IN_CONSULTATION 就诊；医技服务可用",
        "1) 医生开立检查/检验申请；2) 检查医生/检验医生录入结果；3) 门诊病历首页读取结果",
        "申请状态由 CREATED 流转到 RESULTED；结果可被 getVisitClinicalBundle 与病历首页读取；HIS 事件幂等",
    ),
    (
        "TN-F-017",
        "药房/计费",
        "US17 处方缴费、发药与退药",
        "TN-F-010 处方已确认；患者完成支付",
        "1) 药房发药；2) 查询发药状态；3) 发起退药并完成退费",
        "发药后 prescription.status=DISPENSED；退药生成反向库存与退费单；状态机不允许重复发药",
    ),
    (
        "TN-F-018",
        "平台/权限",
        "US18 患者越权访问医生接口",
        "patient_demo token 已获取",
        "1) 用患者 token 调 POST /api/ai/agent/prescription/assist；2) 用患者 token 调 /api/outpatient/doctor/visit-overviews",
        "均返回 403 FORBIDDEN；消息分别含 role PATIENT cannot access...与权限不足；无业务数据泄露",
    ),
    (
        "TN-F-019",
        "平台/异常",
        "US18 非法参数与脏输入",
        "任意有效 token",
        "1) triage/chat 传 message=\"\"；2) prescription/assist 缺 visitCaseId；3) confirm 缺 Idempotency-Key",
        "HTTP 400、code=VALIDATION_FAILED；错误消息指出具体字段；不产生写操作",
    ),
    (
        "TN-F-020",
        "平台/一致性",
        "US18 待办过期/重放/并发确认",
        "已签发待办并记录 token",
        "1) 等待超过 15 分钟后 confirm；2) 并发两次 confirm；3) 用错误 token confirm",
        "过期/已消费/租约冲突均 409 STATE_CONFLICT；错误 token 403 FORBIDDEN confirmationToken mismatch；最多一次真实写入",
    ),
]

PERFORMANCE_ROWS: list[tuple[str, str, str, str, str, str, str, str]] = [
    ("认证鉴权 /api/auth/me", "10/30/50/100", "待实测", "待实测", "待实测", "待实测", "P95≤300ms，错误率<1%", "待回填"),
    ("科室热读 /api/catalog/departments", "10/30/50/100", "待实测", "待实测", "待实测", "待实测", "P95≤200ms，错误率<2%", "待回填"),
    ("排班热读 /api/catalog/schedules/available", "10/30/50/100", "待实测", "待实测", "待实测", "待实测", "P95≤300ms，错误率<2%", "待回填"),
    ("T4-1 /api/ai/agent/triage/chat", "10/30/50/100", "待实测", "待实测", "待实测", "待实测", "P95≤5s，错误率<5%", "待回填"),
    ("T4-2 /api/ai/agent/prescription/assist", "10/30/50/100", "待实测", "待实测", "待实测", "待实测", "P95≤6s，错误率<5%", "待回填"),
    ("T4-3 /api/ai/agent/medical-record/assist", "10/30/50/100", "待实测", "待实测", "待实测", "待实测", "P95≤6s，错误率<5%", "待回填"),
]

CHAIN_ROWS: list[tuple[str, str, str, str, str]] = [
    (
        "1. 患者发起导诊",
        "POST /api/ai/agent/triage/chat",
        "recordId / pendingActionId",
        "patientId → preConsultationSessionId",
        "待回填（贴 smoke 输出）",
    ),
    (
        "2. 确认挂号",
        "POST /api/ai/agent/triage/confirm",
        "registrationId / registrationNo",
        "pendingActionId → registrationId",
        "待回填",
    ),
    (
        "3. 医生读取就诊",
        "POST /api/ai/agent/prescription/assist",
        "visitCaseId / prescriptionId",
        "registrationId → visitCaseId",
        "待回填",
    ),
    (
        "4. 处方保存与确认",
        "POST /api/ai/agent/prescription/confirm",
        "prescriptionNo / confirmedAiReviewId",
        "prescriptionId → aiReviewRecordId",
        "待回填",
    ),
    (
        "5. 病历生成与归档",
        "POST /api/ai/agent/medical-record/confirm",
        "recordNo / archiveNo",
        "visitCaseId → recordId → archiveId",
        "待回填",
    ),
    (
        "6. 门诊回读",
        "GET /api/outpatient/visit-cases/{id}/medical-record-home",
        "recordNo / archiveNo",
        "archiveNo → 门诊病历首页",
        "待回填",
    ),
]

DEFECT_ROWS: list[tuple[str, ...]] = [
    ("D-01", "待定", "待回填（如无缺陷填写“无”）", "待回填", "待回填", "待回填"),
    ("D-02", "待定", "待回填", "待回填", "待回填", "待回填"),
]

SCREENSHOT_ROWS: list[tuple[str, ...]] = [
    ("S1", "配置", "WebRunner/k6 场景与并发梯度（10/30/50/100）", "待回填：docs/swt3-shots/…", "待采集"),
    ("S2", "性能", "科室/排班 Redis 热读 P95", "待回填", "待采集"),
    ("S3", "性能", "T4-1 导诊对话响应与 toolCalls", "待回填", "待采集"),
    ("S4", "性能", "T4-2 处方助手响应与 toolCalls", "待回填", "待采集"),
    ("S5", "性能", "T4-3 病历助手响应与 toolCalls", "待回填", "待采集"),
    ("S6", "功能", "T4-1 确认挂号成功（registrationNo）", "待回填", "待采集"),
    ("S7", "功能", "T4-2 处方确认成功（prescriptionNo）", "待回填", "待采集"),
    ("S8", "功能", "T4-3 病历归档成功（recordNo/archiveNo）", "待回填", "待采集"),
    ("S9", "功能", "数据打通链路：挂号→就诊→处方→病历", "待回填", "待采集"),
    ("S10", "监控", "峰值 CPU/内存/连接数", "待回填", "待采集"),
]

T12_MEMBER_ROWS: list[tuple[str, ...]] = [
    ("成员1", "待填学号", "待填（如：项目经理/后端/AI/前端/测试）", "待填", "待小组公示后确认"),
    ("成员2", "待填学号", "待填", "待填", "待小组公示后确认"),
    ("成员3", "待填学号", "待填", "待填", "待小组公示后确认"),
    ("成员4", "待填学号", "待填", "待填", "待小组公示后确认"),
    ("成员5", "待填学号", "待填", "待填", "待小组公示后确认"),
    ("合计", "—", "—", "100%（待确认）", "全体签字"),
]

T12_SCREENSHOT_ROWS: list[tuple[str, ...]] = [
    ("V1", "视频", "T4-1 AI 导诊（含确认挂号）", "deliverables/demo/T4-1.mp4", "待录制"),
    ("V2", "视频", "T4-2 AI 处方助手（含保存/覆核）", "deliverables/demo/T4-2.mp4", "待录制"),
    ("V3", "视频", "T4-3 AI 病历助手（含归档）", "deliverables/demo/T4-3.mp4", "待录制"),
    ("V4", "视频", "T12 联合交付总览", "deliverables/demo/T12.mp4", "待录制"),
    ("P1", "截图", "产品首页/登录页/三大 AI 面板", "待回填", "待采集"),
    ("P2", "截图", "API 文档 Knife4j /doc.html", "待回填", "待采集"),
    ("P3", "截图", "性能汇总（TPS/P95/P99/错误率）", "待回填", "待采集"),
    ("P4", "截图", "成员/贡献率公示与签字", "待回填", "待采集"),
]

# ---------------------------------------------------------------------------
# OOXML helpers (WordprocessingML fragments; the template root already declares w)
# ---------------------------------------------------------------------------


def esc(value: object) -> str:
    return html.escape("" if value is None else str(value), quote=False)


def xml_text_runs(text: str, *, bold: bool = False, size: int = 21,
                  color: str | None = None, underline: bool = False) -> str:
    props = [
        '<w:rFonts w:ascii="宋体" w:eastAsia="宋体" w:hAnsi="宋体" w:cs="宋体"/>',
        f'<w:sz w:val="{size}"/><w:szCs w:val="{size}"/>',
    ]
    if bold:
        props.append("<w:b/><w:bCs/>")
    if underline:
        props.append('<w:u w:val="single"/>')
    if color:
        props.append(f'<w:color w:val="{color}"/>')
    run_props = "<w:rPr>" + "".join(props) + "</w:rPr>"
    return f'<w:r>{run_props}<w:t xml:space="preserve">{esc(text)}</w:t></w:r>'


def paragraph(text: str = "", *, bold: bool = False, size: int = 21,
              align: str = "both", before: int = 0, after: int = 60,
              page_break_before: bool = False, color: str | None = None) -> str:
    p_pr = ["<w:pPr>"]
    if page_break_before:
        p_pr.append("<w:pageBreakBefore/>")
    p_pr.append(
        f'<w:spacing w:before="{before}" w:after="{after}" w:line="300" w:lineRule="auto"/>'
    )
    p_pr.append(f'<w:jc w:val="{align}"/>')
    p_pr.append("</w:pPr>")
    if text == "":
        return "<w:p>" + "".join(p_pr) + "</w:p>"
    runs = "".join(xml_text_runs(line, bold=bold, size=size, color=color)
                   for line in str(text).split("\n"))
    return "<w:p>" + "".join(p_pr) + runs + "</w:p>"


def heading(text: str, level: int = 1) -> str:
    size = 30 if level == 1 else 26
    return paragraph(text, bold=True, size=size, align="left", before=220, after=100,
                     color="1F3864" if level == 1 else "2E5395")


def page_break() -> str:
    return '<w:p><w:r><w:br w:type="page"/></w:r></w:p>'


def table(headers: Sequence[str], rows: Iterable[Sequence[object]],
          widths: Sequence[int] | None = None, *, font_size: int = 16) -> str:
    headers = list(headers)
    rows = [list(row) for row in rows]
    column_count = len(headers)
    if column_count == 0:
        return ""
    if widths is None:
        widths = [1] * column_count
    width_sum = sum(widths)
    normalized = [max(1, round(5000 * width / width_sum)) for width in widths]
    # Make the pct widths add up to exactly 5000.
    normalized[-1] += 5000 - sum(normalized)

    border = (
        '<w:tblBorders>'
        '<w:top w:val="single" w:sz="6" w:space="0" w:color="8EA9DB"/>'
        '<w:left w:val="single" w:sz="6" w:space="0" w:color="8EA9DB"/>'
        '<w:bottom w:val="single" w:sz="6" w:space="0" w:color="8EA9DB"/>'
        '<w:right w:val="single" w:sz="6" w:space="0" w:color="8EA9DB"/>'
        '<w:insideH w:val="single" w:sz="4" w:space="0" w:color="B4C6E7"/>'
        '<w:insideV w:val="single" w:sz="4" w:space="0" w:color="B4C6E7"/>'
        '</w:tblBorders>'
    )
    tbl_pr = (
        '<w:tblPr><w:tblW w:w="5000" w:type="pct"/>' + border +
        '<w:tblCellMar><w:top w:w="40" w:type="dxa"/><w:left w:w="70" w:type="dxa"/>'
        '<w:bottom w:w="40" w:type="dxa"/><w:right w:w="70" w:type="dxa"/></w:tblCellMar>'
        '<w:tblLayout w:type="fixed"/></w:tblPr>'
    )
    grid = "<w:tblGrid>" + "".join(
        f'<w:gridCol w:w="{int(9360 * width / 5000)}"/>' for width in normalized
    ) + "</w:tblGrid>"

    def cell_lines(value: object) -> str:
        text = "" if value is None else str(value)
        lines = text.split("\n")
        if not lines:
            lines = [""]
        return "".join(
            paragraph(line, size=font_size, align="left", after=0) for line in lines
        )

    trs = []
    header_cells = "".join(
        f'<w:tc><w:tcPr><w:tcW w:w="{width}" w:type="pct"/>'
        '<w:shd w:val="clear" w:color="auto" w:fill="D9E2F3"/>'
        '<w:vAlign w:val="center"/></w:tcPr>'
        + paragraph(str(value), bold=True, size=font_size, align="center", after=0)
        + "</w:tc>"
        for value, width in zip(headers, normalized)
    )
    trs.append(
        "<w:tr><w:trPr><w:tblHeader/><w:cantSplit/></w:trPr>" + header_cells + "</w:tr>"
    )
    for row in rows:
        cells = []
        for index, width in enumerate(normalized):
            value = row[index] if index < len(row) else ""
            cells.append(
                f'<w:tc><w:tcPr><w:tcW w:w="{width}" w:type="pct"/>'
                '<w:vAlign w:val="top"/></w:tcPr>' + cell_lines(value) + "</w:tc>"
            )
        trs.append("<w:tr><w:trPr><w:cantSplit/></w:trPr>" + "".join(cells) + "</w:tr>")
    return "<w:tbl>" + tbl_pr + grid + "".join(trs) + "</w:tbl>" + paragraph("", after=40)


def code_block(lines: Sequence[str]) -> str:
    return "".join(
        paragraph(line, size=16, align="left", after=0) for line in lines
    )


# ---------------------------------------------------------------------------
# Document content
# ---------------------------------------------------------------------------


def t10_blocks() -> str:
    blocks: list[str] = [T10_MARKER, page_break()]
    blocks.append(paragraph("T10 集成测试报告（草稿）", bold=True, size=36, align="center", after=120))
    blocks.append(paragraph(
        "本稿由 scripts/generate-swt3-docx.py 基于 SWT3-1/T10/文档模板/模板.docx 自动生成，"
        "保留模板原有内容并追加项目实测数据骨架。所有“待回填”项必须由小组按真实截图、日志和"
        "k6/WebRunner 结果补齐后再提交。",
        size=18, after=100))
    blocks.append(paragraph(
        "范围：T4-1 AI 导诊、T4-2 AI 处方助手、T4-3 AI 病历助手，以及支撑其数据打通的挂号、"
        "门诊、医技、药房、计费与权限链路。",
        size=18, after=100))

    blocks.append(heading("1. 测试范围与三大子系统", 1))
    blocks.append(table(
        ["子系统", "对应任务", "核心能力", "关键接口", "覆盖用户故事"],
        [
            ("T4-1 AI 导诊", "T4-1", "多轮问诊、科室/排班推荐、Tool Calling 确认挂号",
             "triage/chat、triage/confirm", "US03~US06"),
            ("T4-2 AI 处方助手", "T4-2", "临床资料读取、药品检索、DDI/过敏复核、处方保存/覆核",
             "prescription/assist、prescription/confirm", "US07~US11"),
            ("T4-3 AI 病历助手", "T4-3", "规则解析、八字段病历生成、Tool Calling 保存归档",
             "medical-record/assist、medical-record/confirm", "US12~US15"),
            ("平台与业务底座", "T1/T2/T9/T12", "认证/权限、挂号/门诊/医技/药房/计费、通知与运维",
             "/api/auth/**、/api/registrations/**、/api/outpatient/**、/api/prescriptions/**", "US01~US02、US16~US18"),
        ],
        [14, 8, 30, 28, 20]))

    blocks.append(heading("2. 功能测试用例（TN-F-001 ~ TN-F-020）", 1))
    blocks.append(paragraph(
        "以下用例为项目真实功能路径；操作步骤中的接口均与 docs/api/T4-1、T4-2、T4-3 文档一致。"
        "“实测结果/结论”留空，必须由执行人贴真实返回值（含生成 ID）或截图后填写，不得只写“通过”。",
        size=18, after=80))
    blocks.append(table(
        ["用例编号", "子系统", "用户故事", "前置条件", "操作步骤", "预期结果", "实测结果", "结论"],
        [(*case, "", "") for case in FUNCTIONAL_CASES],
        [8, 8, 12, 14, 24, 18, 9, 7], font_size=15))

    blocks.append(heading("3. 性能测试指标（WebRunner / k6）", 1))
    blocks.append(paragraph(
        "压测环境、并发梯度（10/30/50/100）、参数化与截图位见 scripts/perf/webrunner-scenarios.md；"
        "k6 脚本为 scripts/perf/swt3-load-test.js。DEGRADED 与 SPRING_AI 必须分别标注，不得混用。",
        size=18, after=80))
    blocks.append(table(
        ["场景", "并发", "TPS", "P50(ms)", "P95(ms)", "P99(ms)", "错误率", "门限", "结论"],
        [(row[0], row[1], row[2], row[3], row[4], row[5], row[6], row[7], "待回填")
         for row in PERFORMANCE_ROWS],
        [24, 9, 7, 7, 7, 7, 8, 11, 6], font_size=15))
    blocks.append(paragraph(
        "性能结论必须附 S1~S5 截图；若为 DEGRADED，P95 只代表确定性工具编排时延，不能外推为大模型时延。",
        size=16, after=80))

    blocks.append(heading("4. 三子系统数据打通佐证", 1))
    blocks.append(paragraph(
        "按“患者挂号 → 医生就诊 → 处方 → 病历归档 → 门诊回读”顺序填写真实主键，确保跨服务 ID 能互相追溯。",
        size=18, after=80))
    blocks.append(table(
        ["链路步骤", "接口", "业务主键", "关联字段", "实测值（含 ID/时间戳）"],
        CHAIN_ROWS, [14, 24, 18, 22, 22], font_size=15))

    blocks.append(heading("5. 缺陷与风险", 1))
    blocks.append(table(
        ["编号", "严重级别", "现象", "影响范围", "处理状态", "证据"],
        DEFECT_ROWS, [8, 10, 30, 18, 14, 20], font_size=15))

    blocks.append(heading("6. 成员姓名 / 学号 / 贡献率", 1))
    blocks.append(paragraph(
        "贡献率须在小组内公示并共同认可；按 T1 要求，一经提交不得修改。请逐项替换占位内容。",
        size=18, after=80))
    blocks.append(table(
        ["成员", "学号", "承担角色", "贡献率", "确认方式"],
        T12_MEMBER_ROWS, [12, 16, 32, 16, 24], font_size=16))
    blocks.append(paragraph(
        "小组负责人签字：____________________    日期：__________    全体成员签字：____________________________",
        size=16, after=120))

    blocks.append(heading("7. 实测截图与视频清单", 1))
    blocks.append(table(
        ["编号", "类型", "内容", "文件路径", "采集状态"],
        SCREENSHOT_ROWS, [8, 10, 38, 28, 16], font_size=15))

    blocks.append(heading("8. 复现命令", 1))
    blocks.append(code_block([
        "# 1) 启动完整栈（MySQL/Redis/网关/各服务）",
        "docker compose up -d --build",
        "# 2) 冒烟：真实两阶段写入 + toolCalls 断言 + 清理",
        "bash scripts/smoke-swt3-agents.sh",
        "# 3) 性能：k6 10/30/50/100 梯度",
        "BASE_URL=http://127.0.0.1:8080 AI_MODE=DEGRADED \\",
        "  PATIENT_TOKEN=... DOCTOR_TOKEN=... VISIT_CASE_ID=... \\",
        "  k6 run scripts/perf/swt3-load-test.js",
        "# 4) OpenAPI：OPENAPI_ENABLED=true 后访问 http://127.0.0.1:8080/doc.html",
    ]))

    blocks.append(heading("9. 人工回填说明", 1))
    for line in [
        "1. 功能用例：逐条执行 TN-F-001~TN-F-020，把真实返回片段（含 registrationNo / prescriptionNo / "
        "recordNo / archiveNo）填入“实测结果”，结论写“通过/不通过/阻塞”。",
        "2. 性能表：用 WebRunner 或 k6 在 10/30/50/100 并发下采集 TPS、P50/P95/P99、错误率，附 S2~S5 截图。",
        "3. 数据打通：用同一就诊病例串起 T4-1→T4-2→T4-3，记录主键与时间戳，附 S9 截图。",
        "4. 成员表：替换姓名、学号、角色、贡献率，完成公示与签字。",
        "5. 视频：按 docs/swt3-drafts/demo-recording-scripts.md 录制并压缩到 <50MB。",
        "6. 如发现缺陷，把 D-01/D-02 替换为真实缺陷编号、严重级别与复现证据。",
    ]:
        blocks.append(paragraph(line, size=17, after=60))
    blocks.append(paragraph(
        "注意：本文件为草稿，模板原有页面未被删除；提交前请通读全文，删除本段说明与所有“待回填”字样。",
        bold=True, size=18, color="C00000", after=80))
    return "".join(blocks)


def t12_blocks() -> str:
    blocks: list[str] = [T12_MARKER, page_break()]
    blocks.append(paragraph("T12 产品交付 / 联合交付说明书（草稿）", bold=True, size=36,
                            align="center", after=120))
    blocks.append(paragraph(
        "本稿由 scripts/generate-swt3-docx.py 基于 SWT3-1/T12/文档模板/模板.docx 自动生成。"
        "产品介绍、联合交付数据打通、部署运行、API 索引、视频与交付物清单已按当前代码整理；"
        "成员信息、截图、视频与实测指标为结构化占位，需人工补齐。",
        size=18, after=100))

    blocks.append(heading("1. 产品介绍", 1))
    blocks.append(paragraph(
        "CloudClinic 智慧门诊是面向“患者—医生—药房—医技—管理”全流程的微服务平台："
        "患者端完成建档、AI 预问诊、选号挂号与缴费；医生端完成接诊、处方、检查检验与病历归档；"
        "药房、医技、收费与运维端分别承担发药退药、结果回传、费用结算与事件补偿。",
        size=18, after=80))
    blocks.append(paragraph(
        "本交付重点为三个 AI 助手：T4-1 导诊助手（对话 + 科室/排班 Tool Calling + 确认挂号）、"
        "T4-2 处方助手（临床资料读取 + 药品检索 + DDI/过敏复核 + 处方保存/覆核）、"
        "T4-3 病历助手（诊疗规则解析 + 八字段病历生成 + 保存归档）。三者均采用“只读工具 + 两阶段 "
        "pendingAction + 一次性 confirmationToken”的安全写模型，模型无法直接写库。",
        size=18, after=80))
    blocks.append(table(
        ["层", "组件", "职责"],
        [
            ("接入层", "api-gateway", "统一路由、JWT 校验、OpenAPI 聚合、WebSocket 代理"),
            ("业务微服务", "auth/patient/registration/outpatient/medical-tech/treatment/prescription/"
                        "billing/pharmacy/medical-record/notification/ops", "领域状态机与事务"),
            ("AI 层", "ai-service + Spring AI + DeepSeek + RAG + Tool Calling", "场景编排、Prompt、知识检索、工具审计"),
            ("数据层", "MySQL 8 + Redis + Flyway", "业务库、目录热读、迁移与种子"),
            ("前端", "Vue 3 + Vite（患者门户/医生站/管理端）", "三大 AI 面板、统一 AiToolTracePanel"),
        ],
        [12, 42, 46], font_size=16))

    blocks.append(heading("2. 联合交付与数据打通", 1))
    blocks.append(paragraph(
        "联合交付以真实业务主键打通三个子系统，不使用前端静态假数据。链路如下：",
        size=18, after=80))
    blocks.append(table(
        ["链路步骤", "接口", "业务主键", "关联字段", "实测值"],
        CHAIN_ROWS, [14, 24, 18, 22, 22], font_size=15))
    blocks.append(paragraph(
        "联合交付要求：同一患者、同一就诊病例贯穿 T4-1→T4-2→T4-3；三端风格一致；所有写操作均有幂等键、"
        "审计记录与可回读状态。演示时按 docs/swt3-drafts/demo-recording-scripts.md 的 T12 分镜执行。",
        size=17, after=80))

    blocks.append(heading("3. 功能清单与演示索引", 1))
    blocks.append(table(
        ["任务", "交付物", "演示重点", "证据"],
        [
            ("T4-1 AI 导诊", "源码 + API 文档 + 演示.mp4", "多轮问诊→科室/排班→确认挂号", "registrationNo、toolCalls"),
            ("T4-2 AI 处方助手", "源码 + API 文档 + 演示.mp4", "临床资料→药品/DDI→保存/覆核", "prescriptionNo、riskLevel、toolCalls"),
            ("T4-3 AI 病历助手", "源码 + API 文档 + 演示.mp4", "规则→八字段→归档", "recordNo/archiveNo、toolCalls"),
            ("T12 联合交付", "说明书 + 联合演示.mp4", "三子系统数据打通与风格一致", "链路截图、视频"),
        ],
        [16, 30, 34, 20], font_size=16))

    blocks.append(heading("4. 部署与运行", 1))
    blocks.append(code_block([
        "# 1) 准备环境变量（至少设置 JWT_SIGNING_SECRET / SERVICE_TOKEN_SECRET）",
        "cp .env.example .env",
        "# 2) 启动（首次构建较慢）",
        "docker compose up -d --build",
        "# 3) 健康检查",
        "curl -fsS http://127.0.0.1:8080/actuator/health | jq .",
        "# 4) 前端",
        "#    http://127.0.0.1:5173",
        "# 5) API 文档（需 OPENAPI_ENABLED=true）",
        "#    http://127.0.0.1:8080/doc.html",
        "# 6) AI 模式：未配置 DEEPSEEK_API_KEY 时自动 DEGRADED；配置后为 SPRING_AI",
    ]))
    blocks.append(paragraph(
        "演示/答辩环境可使用演示账号（统一密码 password）：patient_demo、doctor_resp_demo、"
        "cashier_demo、pharmacy_demo、admin_demo。生产 profile 会锁定演示账号，禁止在公网沿用。",
        size=17, after=80))

    blocks.append(heading("5. API 文档索引", 1))
    blocks.append(table(
        ["文档", "内容", "路径"],
        [
            ("T4-1 导诊 API", "接口清单、JWT/Idempotency-Key、两阶段时序、工具 Schema、错误码、curl、Knife4j",
             "docs/api/T4-1-ai-triage-api.md"),
            ("T4-2 处方 API", "同上，含 DDI/过敏高风险与续接确认",
             "docs/api/T4-2-prescription-assistant-api.md"),
            ("T4-3 病历 API", "同上，含诊疗规则、八字段、归档续接",
             "docs/api/T4-3-medical-record-assistant-api.md"),
        ],
        [16, 56, 28], font_size=16))

    blocks.append(heading("6. 演示视频与压缩", 1))
    blocks.append(paragraph(
        "四份视频均要求 <5 分钟、<50MB。分镜、账号与无阻断路径见 docs/swt3-drafts/demo-recording-scripts.md。"
        "统一压缩命令：",
        size=18, after=80))
    blocks.append(code_block([
        "ffmpeg -y -i raw.mp4 \\",
        "  -vf \"scale=1920:-2,fps=30\" \\",
        "  -c:v libx264 -preset slow -crf 26 -pix_fmt yuv420p \\",
        "  -c:a aac -b:a 96k -movflags +faststart \\",
        "  T4-1.mp4",
        "ls -lh T4-1.mp4   # 必须 < 50MB",
        "ffprobe -v error -show_entries format=duration,size -of default=nw=1 T4-1.mp4",
    ]))
    blocks.append(paragraph(
        "若仍超过 50MB：先裁剪静默段，再提高 CRF（28~30）或降到 1600×900；不要只截前 30 秒导致关键链路缺失。",
        size=16, after=80))

    blocks.append(heading("7. 成员姓名 / 学号 / 贡献率", 1))
    blocks.append(paragraph(
        "按 T1 要求公示后填写；贡献率按小组内部核算，不按联合大团队核算。提交后不可修改。",
        size=18, after=80))
    blocks.append(table(
        ["成员", "学号", "承担角色", "贡献率", "确认方式"],
        T12_MEMBER_ROWS, [12, 16, 32, 16, 24], font_size=16))
    blocks.append(paragraph(
        "小组负责人签字：____________________    日期：__________    全体成员签字：____________________________",
        size=16, after=120))

    blocks.append(heading("8. 实测截图与视频清单", 1))
    blocks.append(table(
        ["编号", "类型", "内容", "文件路径", "状态"],
        T12_SCREENSHOT_ROWS, [8, 10, 38, 28, 16], font_size=15))

    blocks.append(heading("9. 交付物清单", 1))
    blocks.append(table(
        ["交付物", "生成方式", "校验"],
        [
            ("源码.rar（无 rar 时回退 源码.zip）", "bash scripts/package-swt3-source.sh",
             "排除 .git/SWT3-1/target/node_modules/dist/.env/deliverables"),
            ("T10-集成测试报告-草稿.docx", "python3 scripts/generate-swt3-docx.py", "zip 完整性 + document.xml 可解析"),
            ("T12-交付说明书-草稿.docx", "python3 scripts/generate-swt3-docx.py", "同上"),
            ("T4-1/T4-2/T4-3 演示.mp4", "按 demo-recording-scripts.md 录制 + ffmpeg", "<5 分钟、<50MB"),
            ("API 文档", "docs/api/*.md", "与 AiAgentController/DTO 对齐"),
        ],
        [26, 42, 32], font_size=16))

    blocks.append(heading("10. 已知限制与人工回填", 1))
    for line in [
        "1. 图形验证码是安全特性：自动化登录需人工完成一次，或用已签发 token；不要为压测关闭验证码。",
        "2. 病历归档是审计证据，公开 API 无删除；重复演示请使用独立就诊病例。",
        "3. 联合交付需 2~3 个小团队数据打通；本稿仅给出链路骨架，跨团队接口以对方文档为准。",
        "4. 成员姓名/学号/贡献率、截图、视频、性能实测值必须人工补齐，脚本不会伪造。",
        "5. 若使用 DEGRADED 模式演示，必须在视频与报告中标注“确定性降级”，不可宣称真实大模型时延。",
    ]:
        blocks.append(paragraph(line, size=17, after=60))

    blocks.append(heading("11. 验收命令", 1))
    blocks.append(code_block([
        "bash -n scripts/smoke-swt3-agents.sh",
        "bash -n scripts/package-swt3-source.sh",
        "python3 -m py_compile scripts/generate-swt3-docx.py",
        "python3 scripts/generate-swt3-docx.py --dry-run",
        "bash scripts/package-swt3-source.sh --dry-run",
    ]))
    blocks.append(paragraph(
        "本文件为草稿：提交前删除本段说明与所有“待回填/待采集/待录制”占位。",
        bold=True, size=18, color="C00000", after=80))
    return "".join(blocks)


# ---------------------------------------------------------------------------
# DOCX (OOXML) injection
# ---------------------------------------------------------------------------


def validate_template(path: Path) -> None:
    if not path.is_file():
        raise FileNotFoundError(f"模板不存在: {path}")
    if path.stat().st_size <= 0:
        raise ValueError(f"模板为空: {path}")
    with zipfile.ZipFile(path) as archive:
        names = set(archive.namelist())
        for required in ("[Content_Types].xml", "word/document.xml"):
            if required not in names:
                raise ValueError(f"模板缺少 {required}: {path}")
        xml = archive.read("word/document.xml")
    ET.fromstring(xml)


def append_blocks(template: Path, output: Path, blocks_xml: str, marker: str) -> None:
    with zipfile.ZipFile(template) as source:
        entries = [(info, source.read(info.filename)) for info in source.infolist()]

    changed = False
    rewritten: list[tuple[zipfile.ZipInfo, bytes]] = []
    for info, data in entries:
        if info.filename == "word/document.xml":
            xml = data.decode("utf-8")
            if marker in xml:
                raise ValueError(f"模板/输出已包含生成标记，拒绝重复注入: {info.filename}")
            insert_at = xml.rfind("<w:sectPr")
            if insert_at < 0:
                insert_at = xml.rfind("</w:body>")
            if insert_at < 0:
                raise ValueError("word/document.xml 缺少 w:sectPr 与 </w:body>")
            xml = xml[:insert_at] + blocks_xml + xml[insert_at:]
            data = xml.encode("utf-8")
            changed = True
        rewritten.append((info, data))

    if not changed:
        raise ValueError("未找到 word/document.xml，无法注入内容")

    output.parent.mkdir(parents=True, exist_ok=True)
    handle, temporary = tempfile.mkstemp(prefix=".swt3-docx-", suffix=".docx", dir=str(output.parent))
    os.close(handle)
    try:
        with zipfile.ZipFile(temporary, "w") as target:
            for info, data in rewritten:
                clone = zipfile.ZipInfo(info.filename, date_time=info.date_time)
                clone.compress_type = info.compress_type
                clone.external_attr = info.external_attr
                clone.internal_attr = info.internal_attr
                clone.create_system = info.create_system
                clone.comment = info.comment
                target.writestr(clone, data)
        validate_output(Path(temporary), marker)
        os.replace(temporary, output)
        os.chmod(output, 0o644)
    except Exception:
        try:
            os.unlink(temporary)
        except FileNotFoundError:
            pass
        raise


def validate_output(path: Path, marker: str) -> None:
    with zipfile.ZipFile(path) as archive:
        bad = archive.testzip()
        if bad is not None:
            raise ValueError(f"生成的 docx zip 条目损坏: {bad}")
        if "word/document.xml" not in archive.namelist():
            raise ValueError("生成的 docx 缺少 word/document.xml")
        xml = archive.read("word/document.xml")
    if marker.encode("utf-8") not in xml:
        raise ValueError("生成的 docx 未包含注入标记")
    root = ET.fromstring(xml)
    body = root.find(f"{{{W_NS}}}body")
    if body is None:
        raise ValueError("生成的 docx document.xml 缺少 w:body")


def generate_one(template: Path, output: Path, blocks_xml: str, marker: str) -> None:
    validate_template(template)
    append_blocks(template, output, blocks_xml, marker)
    validate_output(output, marker)
    print(f"[docx] 已生成 {output} ({output.stat().st_size // 1024} KiB)")


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Generate SWT3 T10/T12 draft .docx from official templates")
    parser.add_argument("--dry-run", action="store_true", help="校验模板与内容生成逻辑，不写文件")
    parser.add_argument("--root", default=str(DEFAULT_ROOT), help="仓库根目录（默认脚本上一级）")
    parser.add_argument("--out-dir", default="deliverables", help="输出目录（默认 deliverables）")
    args = parser.parse_args(argv)

    root = Path(args.root).resolve()
    out_dir = Path(args.out_dir)
    if not out_dir.is_absolute():
        out_dir = root / out_dir
    t10_template = root / T10_TEMPLATE_REL
    t12_template = root / T12_TEMPLATE_REL

    has_python_docx = importlib.util.find_spec("docx") is not None
    if has_python_docx:
        print("[docx] 检测到 python-docx；为保证可复现，仍使用标准库 zipfile + OOXML 写入")
    else:
        print("[docx] 未安装 python-docx，已优雅降级为标准库 zipfile + OOXML 写入（不会崩溃）")

    outputs = [out_dir / T10_OUTPUT_NAME, out_dir / T12_OUTPUT_NAME]
    print(f"[docx] 模板 T10: {t10_template}")
    print(f"[docx] 模板 T12: {t12_template}")

    if args.dry_run:
        print("[docx] DRY RUN — 不创建任何文件")
        for template in (t10_template, t12_template):
            try:
                validate_template(template)
            except Exception as exc:  # noqa: BLE001 - CLI boundary, report without traceback
                print(f"[docx][FAIL] {exc}", file=sys.stderr)
                return 2
        t10_xml = t10_blocks()
        t12_xml = t12_blocks()
        print(f"[docx] T10 用例数: {len(FUNCTIONAL_CASES)}（TN-F-001 ~ {FUNCTIONAL_CASES[-1][0]}），"
              f"注入片段 {len(t10_xml)} 字符")
        print(f"[docx] T12 链路行: {len(CHAIN_ROWS)}，注入片段 {len(t12_xml)} 字符")
        print(f"[docx] 计划输出: {outputs[0]}")
        print(f"[docx] 计划输出: {outputs[1]}")
        print("[docx] dry-run 通过（模板可解析，内容生成无异常）")
        return 0

    try:
        generate_one(t10_template, outputs[0], t10_blocks(), T10_MARKER)
        generate_one(t12_template, outputs[1], t12_blocks(), T12_MARKER)
    except FileNotFoundError as exc:
        print(f"[docx][FAIL] {exc}", file=sys.stderr)
        print("[docx] 请确认在仓库根目录执行，或通过 --root 指定包含 SWT3-1/ 的目录", file=sys.stderr)
        return 2
    except Exception as exc:  # noqa: BLE001 - CLI boundary, report without traceback
        print(f"[docx][FAIL] 生成失败: {exc}", file=sys.stderr)
        print("[docx] 未安装 python-docx 不影响本脚本；若模板损坏，请从任务资料重新解压 模板.docx",
              file=sys.stderr)
        return 1

    print("[docx] 全部生成并通过 zip 完整性与 document.xml 解析校验")
    print("[docx] 请人工补齐成员姓名/学号/贡献率、实测截图、视频与性能指标后再提交")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
