INSERT INTO knowledge_document (
    document_no, title, scenario, source_type, source_key, version_label,
    knowledge_version, keyword_text, content, enabled, created_at, updated_at, version
)
VALUES
('KDOC-T9-ORDER-001', '检查检验处置适应证与过度医疗控制', 'ORDER_SUGGESTION', 'COURSE_TASK9', 'task9:order-suggestion', 'task9-v1', 1,
 '检查,检验,处置,普通感冒,CT,血常规,CRP,雾化,换药,注射,过度医疗',
 '门诊医嘱建议需要区分检查、检验和处置。检查通常不取样，例如胸片、心电图、超声和 CT；检验通常需要样本，例如血常规、CRP、尿常规；处置包括雾化、换药、注射、护理观察等。普通感冒或轻症上呼吸道感染不应默认开 CT，只有持续高热、呼吸困难、胸痛、肺炎体征或医生判断有并发症风险时才建议影像检查。AI 只能生成建议，检查单、检验单、处置申请必须由医生审核确认后进入收费和执行流程。',
 TRUE, NOW(), NOW(), 0),
('KDOC-T9-EXAM-001', '检查报告初稿与影像复核说明', 'EXAMINATION_REPORT_ASSIST', 'COURSE_TASK9', 'task9:examination-report', 'task9-v1', 1,
 '检查报告,胸片,心电图,超声,影像,复核,最终结果',
 '检查报告辅助应围绕项目名称、检查部位、影像或设备所见、异常描述和建议复核点组织内容。AI 初稿不得写成最终报告，必须提示由检查医生复核确认。报告完成后需要同步回门诊医生端，供医生查看结果、更新诊断并归档到本次就诊记录。',
 TRUE, NOW(), NOW(), 0),
('KDOC-T9-LAB-001', '检验报告解读与样本指标说明', 'LAB_REPORT_ASSIST', 'COURSE_TASK9', 'task9:lab-report', 'task9-v1', 1,
 '检验报告,血常规,CRP,尿常规,样本,指标,参考范围',
 '检验通常来自患者样本，例如血液、尿液或咽拭子。AI 初步检验报告需要展示项目、样本类型、关键指标、参考范围、异常方向和临床相关性提示。血常规白细胞和中性粒升高可提示细菌感染可能，CRP 升高提示炎症活动，但解释必须结合病史和医生判断。最终结果必须由检验医生确认录入。',
 TRUE, NOW(), NOW(), 0),
('KDOC-T9-RECORD-001', '结构化门诊病历生成与病案归档', 'MEDICAL_RECORD_DRAFT', 'COURSE_TASK9', 'task9:medical-record-draft', 'task9-v1', 1,
 '病历,主诉,现病史,既往史,检查摘要,检验摘要,处置摘要,处方,归档',
 'AI 病历草稿应从预问诊、初诊记录、检查检验结果、处置记录、诊断结论、处方、支付和发药状态中提取依据，生成主诉、现病史、既往史、体格检查、检查检验摘要、处置摘要、诊断和治疗意见。AI 输出只是草稿，医生编辑确认后保存正式病历，并与挂号、候诊、收费、发药等资料关联到同一就诊记录。',
 TRUE, NOW(), NOW(), 0),
('KDOC-T9-SCHEDULE-001', 'AI 排班建议约束与号源均衡', 'SCHEDULE_SUGGESTION', 'COURSE_TASK9', 'task9:schedule-suggestion', 'task9-v1', 1,
 '排班,号源,医生工作量,科室,高峰,管理员确认',
 'AI 排班建议需要综合科室、医生资质、日期范围、历史就诊量、停诊约束和号源上限，输出可审核的排班草案。系统应避免把同一医生连续安排超出工作量，也应在呼吸内科、儿科等高峰科室保留足够号源。AI 排班不能直接生效，必须由管理员确认后应用。',
 TRUE, NOW(), NOW(), 0),
('KDOC-T9-RX-001', '处方模板与药品说明安全审核', 'PRESCRIPTION_REVIEW', 'COURSE_TASK9', 'task9:prescription-template-safety', 'task9-v1', 1,
 '处方模板,药品说明,剂量,禁忌,相互作用,人工确认',
 '处方模板只能作为医生录入辅助，不能替代医生确认。AI 处方审核需要结合诊断、患者年龄、过敏史、肝肾功能、检查检验结果、药品剂量、用法频次和相互作用输出风险等级。发现禁忌、重复用药、剂量异常或高风险相互作用时，应记录审核项并提醒医生人工复核。',
 TRUE, NOW(), NOW(), 0),
('KDOC-T9-IMAGE-001', '影像 AI 分析展示与风险边界', 'IMAGE_ANALYSIS', 'COURSE_TASK9', 'task9:image-analysis', 'task9-v1', 1,
 '影像AI,胸片,CT,病灶,可视化,医生复核',
 '影像 AI 分析应展示影像类型、部位、疑似异常、置信度、建议关注区域和不确定性说明。对于普通感冒等轻症场景，AI 不应主动建议 CT；若已有影像资料，AI 只能辅助标注和生成初步说明，最终诊断必须由检查医生或门诊医生确认。',
 TRUE, NOW(), NOW(), 0),
('KDOC-T9-PRECHAT-001', '预问诊追问与分诊摘要保存', 'PRE_CONSULTATION_CHAT', 'COURSE_TASK9', 'task9:pre-consultation-chat', 'task9-v1', 1,
 '预问诊,多轮追问,主诉,病史,摘要,分诊',
 '预问诊应围绕主诉、起病时间、伴随症状、既往史、过敏史、用药史和就诊诉求进行多轮追问。AI 不能给出最终诊断，需要生成可保存的问诊摘要，供智能分诊推荐科室和门诊医生初诊查看。',
 TRUE, NOW(), NOW(), 0);

INSERT INTO knowledge_chunk (
    chunk_no, document_id, sequence_no, scenario, content, keyword_text,
    embedding_json, index_version, enabled, created_at, updated_at, version
)
VALUES
('KCHK-T9-ORDER-001', (SELECT id FROM knowledge_document WHERE document_no = 'KDOC-T9-ORDER-001'), 1, 'ORDER_SUGGESTION',
 '门诊医嘱建议需要区分检查、检验和处置。检查通常不取样，例如胸片、心电图、超声和 CT；检验通常需要样本，例如血常规、CRP、尿常规；处置包括雾化、换药、注射、护理观察等。',
 '检查,检验,处置,血常规,CRP,雾化,换药,注射', '[0.31,0.66,0.24]', 'medical-knowledge-100-v1', TRUE, NOW(), NOW(), 0),
('KCHK-T9-ORDER-002', (SELECT id FROM knowledge_document WHERE document_no = 'KDOC-T9-ORDER-001'), 2, 'ORDER_SUGGESTION',
 '普通感冒或轻症上呼吸道感染不应默认开 CT，只有持续高热、呼吸困难、胸痛、肺炎体征或医生判断有并发症风险时才建议影像检查。',
 '普通感冒,上呼吸道感染,CT,过度医疗,肺炎体征', '[0.52,0.48,0.33]', 'medical-knowledge-100-v1', TRUE, NOW(), NOW(), 0),
('KCHK-T9-ORDER-003', (SELECT id FROM knowledge_document WHERE document_no = 'KDOC-T9-ORDER-001'), 3, 'ORDER_SUGGESTION',
 'AI 只能生成检查、检验和处置建议，检查单、检验单、处置申请必须由医生审核确认后进入收费和执行流程。',
 '医生确认,收费,执行,检查单,检验单,处置申请', '[0.44,0.57,0.21]', 'medical-knowledge-100-v1', TRUE, NOW(), NOW(), 0),
('KCHK-T9-EXAM-001', (SELECT id FROM knowledge_document WHERE document_no = 'KDOC-T9-EXAM-001'), 1, 'EXAMINATION_REPORT_ASSIST',
 '检查报告辅助应围绕项目名称、检查部位、影像或设备所见、异常描述和建议复核点组织内容。',
 '检查报告,检查部位,设备所见,异常描述,复核', '[0.17,0.51,0.29]', 'medical-knowledge-100-v1', TRUE, NOW(), NOW(), 0),
('KCHK-T9-EXAM-002', (SELECT id FROM knowledge_document WHERE document_no = 'KDOC-T9-EXAM-001'), 2, 'EXAMINATION_REPORT_ASSIST',
 'AI 初稿不得写成最终报告，必须提示由检查医生复核确认。报告完成后需要同步回门诊医生端。',
 'AI初稿,最终报告,检查医生,复核,医生端同步', '[0.28,0.49,0.36]', 'medical-knowledge-100-v1', TRUE, NOW(), NOW(), 0),
('KCHK-T9-LAB-001', (SELECT id FROM knowledge_document WHERE document_no = 'KDOC-T9-LAB-001'), 1, 'LAB_REPORT_ASSIST',
 '检验通常来自患者样本，例如血液、尿液或咽拭子。AI 初步检验报告需要展示项目、样本类型、关键指标、参考范围、异常方向和临床相关性提示。',
 '检验报告,样本,血液,尿液,关键指标,参考范围', '[0.63,0.45,0.41]', 'medical-knowledge-100-v1', TRUE, NOW(), NOW(), 0),
('KCHK-T9-LAB-002', (SELECT id FROM knowledge_document WHERE document_no = 'KDOC-T9-LAB-001'), 2, 'LAB_REPORT_ASSIST',
 '血常规白细胞和中性粒升高可提示细菌感染可能，CRP 升高提示炎症活动，但解释必须结合病史和医生判断。',
 '血常规,白细胞,中性粒,CRP,细菌感染,炎症', '[0.71,0.58,0.39]', 'medical-knowledge-100-v1', TRUE, NOW(), NOW(), 0),
('KCHK-T9-RECORD-001', (SELECT id FROM knowledge_document WHERE document_no = 'KDOC-T9-RECORD-001'), 1, 'MEDICAL_RECORD_DRAFT',
 'AI 病历草稿应从预问诊、初诊记录、检查检验结果、处置记录、诊断结论、处方、支付和发药状态中提取依据。',
 '病历草稿,预问诊,初诊,检查检验,处置,处方,支付,发药', '[0.22,0.76,0.44]', 'medical-knowledge-100-v1', TRUE, NOW(), NOW(), 0),
('KCHK-T9-RECORD-002', (SELECT id FROM knowledge_document WHERE document_no = 'KDOC-T9-RECORD-001'), 2, 'MEDICAL_RECORD_DRAFT',
 '结构化病历字段包括主诉、现病史、既往史、体格检查、检查检验摘要、处置摘要、诊断和治疗意见。医生编辑确认后保存正式病历。',
 '主诉,现病史,既往史,体格检查,诊断,治疗意见,医生确认', '[0.35,0.69,0.52]', 'medical-knowledge-100-v1', TRUE, NOW(), NOW(), 0),
('KCHK-T9-SCHEDULE-001', (SELECT id FROM knowledge_document WHERE document_no = 'KDOC-T9-SCHEDULE-001'), 1, 'SCHEDULE_SUGGESTION',
 'AI 排班建议需要综合科室、医生资质、日期范围、历史就诊量、停诊约束和号源上限，输出可审核的排班草案。',
 '排班,科室,医生资质,历史就诊量,停诊,号源', '[0.59,0.61,0.27]', 'medical-knowledge-100-v1', TRUE, NOW(), NOW(), 0),
('KCHK-T9-SCHEDULE-002', (SELECT id FROM knowledge_document WHERE document_no = 'KDOC-T9-SCHEDULE-001'), 2, 'SCHEDULE_SUGGESTION',
 '系统应避免把同一医生连续安排超出工作量，也应在呼吸内科、儿科等高峰科室保留足够号源。AI 排班不能直接生效，必须由管理员确认后应用。',
 '医生工作量,呼吸内科,儿科,高峰,号源,管理员确认', '[0.67,0.73,0.31]', 'medical-knowledge-100-v1', TRUE, NOW(), NOW(), 0),
('KCHK-T9-RX-001', (SELECT id FROM knowledge_document WHERE document_no = 'KDOC-T9-RX-001'), 1, 'PRESCRIPTION_REVIEW',
 '处方模板只能作为医生录入辅助，不能替代医生确认。AI 处方审核需要结合诊断、患者年龄、过敏史、肝肾功能、检查检验结果、药品剂量、用法频次和相互作用输出风险等级。',
 '处方模板,医生确认,过敏史,肝肾功能,剂量,相互作用,风险等级', '[0.46,0.64,0.38]', 'medical-knowledge-100-v1', TRUE, NOW(), NOW(), 0),
('KCHK-T9-RX-002', (SELECT id FROM knowledge_document WHERE document_no = 'KDOC-T9-RX-001'), 2, 'PRESCRIPTION_REVIEW',
 '发现禁忌、重复用药、剂量异常或高风险相互作用时，应记录审核项并提醒医生人工复核。',
 '禁忌,重复用药,剂量异常,高风险相互作用,人工复核', '[0.55,0.58,0.46]', 'medical-knowledge-100-v1', TRUE, NOW(), NOW(), 0),
('KCHK-T9-IMAGE-001', (SELECT id FROM knowledge_document WHERE document_no = 'KDOC-T9-IMAGE-001'), 1, 'IMAGE_ANALYSIS',
 '影像 AI 分析应展示影像类型、部位、疑似异常、置信度、建议关注区域和不确定性说明。',
 '影像AI,影像类型,部位,疑似异常,置信度,关注区域', '[0.49,0.54,0.34]', 'medical-knowledge-100-v1', TRUE, NOW(), NOW(), 0),
('KCHK-T9-IMAGE-002', (SELECT id FROM knowledge_document WHERE document_no = 'KDOC-T9-IMAGE-001'), 2, 'IMAGE_ANALYSIS',
 '对于普通感冒等轻症场景，AI 不应主动建议 CT；若已有影像资料，AI 只能辅助标注和生成初步说明，最终诊断必须由医生确认。',
 '普通感冒,轻症,CT,辅助标注,初步说明,医生确认', '[0.61,0.47,0.42]', 'medical-knowledge-100-v1', TRUE, NOW(), NOW(), 0),
('KCHK-T9-PRECHAT-001', (SELECT id FROM knowledge_document WHERE document_no = 'KDOC-T9-PRECHAT-001'), 1, 'PRE_CONSULTATION_CHAT',
 '预问诊应围绕主诉、起病时间、伴随症状、既往史、过敏史、用药史和就诊诉求进行多轮追问。',
 '预问诊,主诉,起病时间,伴随症状,既往史,过敏史,用药史', '[0.38,0.72,0.37]', 'medical-knowledge-100-v1', TRUE, NOW(), NOW(), 0),
('KCHK-T9-PRECHAT-002', (SELECT id FROM knowledge_document WHERE document_no = 'KDOC-T9-PRECHAT-001'), 2, 'PRE_CONSULTATION_CHAT',
 'AI 不能给出最终诊断，需要生成可保存的问诊摘要，供智能分诊推荐科室和门诊医生初诊查看。',
 '最终诊断,问诊摘要,智能分诊,推荐科室,医生初诊', '[0.43,0.68,0.4]', 'medical-knowledge-100-v1', TRUE, NOW(), NOW(), 0);

UPDATE vector_index_metadata
SET chunk_count = (
        SELECT COUNT(*)
        FROM knowledge_chunk
        WHERE index_version = 'medical-knowledge-100-v1'
          AND enabled = TRUE
    ),
    description = 'Task 9 enriched outpatient RAG index covering triage, pre-consultation, orders, reports, prescription review, medical records, image analysis, and scheduling.',
    updated_at = NOW()
WHERE index_version = 'medical-knowledge-100-v1';

UPDATE prompt_template_definition
SET template_body = CASE scenario
    WHEN 'TRIAGE' THEN '你是门诊智能分诊助手。输入包括患者主诉、症状描述、病史、就诊诉求和 RAG 知识片段。请输出 JSON：recommendedDepartment、recommendedDoctors、urgencyLevel、reasons、manualFallback。不得给出最终诊断，必须说明建议由患者确认并可手动选择科室。'
    WHEN 'PRE_CONSULTATION_CHAT' THEN '你是预问诊追问助手。根据患者上一轮回答、已知病史和 RAG 知识片段生成下一轮追问、阶段性摘要和缺失信息。不得输出最终诊断；如果出现急症信号，提示线下急诊。'
    WHEN 'DIAGNOSTIC_ASSIST' THEN '你是医生初诊辅助诊断助手。根据预问诊摘要、医生初诊记录、体征和 RAG 知识片段输出候选诊断、依据、排除项、风险提示和医生确认建议。结果必须标注仅供医生审核。'
    WHEN 'ORDER_SUGGESTION' THEN '你是门诊检查检验处置建议助手。根据患者资料、初诊记录、候选诊断和 RAG 知识片段输出检查建议、检验建议、处置建议、收费前提和避免过度医疗说明。普通感冒不得默认建议 CT。所有申请必须医生确认。'
    WHEN 'PRESCRIPTION_REVIEW' THEN '你是 AI 处方审核助手。根据诊断、检查检验结果、患者个体信息、药品明细、处方模板来源和 RAG 药品知识输出风险等级、相互作用、剂量问题、禁忌、调整建议和人工确认要求。'
    WHEN 'MEDICAL_RECORD_DRAFT' THEN '你是门诊电子病历草稿助手。根据预问诊、初诊、检查检验结果、处置、诊断、处方、支付、发药和 RAG 知识片段生成结构化病历草稿。输出必须由医生编辑确认后保存。'
    WHEN 'EXAMINATION_REPORT_ASSIST' THEN '你是检查报告初稿助手。根据检查项目、执行摘要、设备或影像所见和 RAG 知识片段生成初步报告、异常所见、建议复核点和不确定性说明。最终报告必须由检查医生确认。'
    WHEN 'LAB_REPORT_ASSIST' THEN '你是检验报告初稿助手。根据检验项目、样本、指标、参考范围和 RAG 知识片段生成指标解读、异常方向、临床相关性和复核提示。最终结果必须由检验医生确认。'
    WHEN 'IMAGE_ANALYSIS' THEN '你是影像 AI 分析说明助手。根据影像元数据、标注结果和 RAG 知识片段输出疑似异常、关注区域、置信度、局限性和医生复核要求。不得替代影像诊断。'
    WHEN 'SCHEDULE_SUGGESTION' THEN '你是门诊排班建议助手。根据科室、医生接诊能力、日期范围、历史就诊量、停诊约束、号源上限和 RAG 知识片段输出排班草案、冲突、均衡原因和管理员确认要求。'
    ELSE template_body
END,
version_note = 'Task 9 enriched prompt variables, structured output, safety rules, and RAG grounding.',
updated_at = NOW()
WHERE scenario IN (
    'TRIAGE','PRE_CONSULTATION_CHAT','DIAGNOSTIC_ASSIST','ORDER_SUGGESTION','PRESCRIPTION_REVIEW',
    'MEDICAL_RECORD_DRAFT','EXAMINATION_REPORT_ASSIST','LAB_REPORT_ASSIST','IMAGE_ANALYSIS','SCHEDULE_SUGGESTION'
);

UPDATE prompt_template_version
SET variable_json = CASE scenario
    WHEN 'TRIAGE' THEN '["patientId","chiefComplaint","symptomDescription","medicalHistory","visitPurpose","ragHits"]'
    WHEN 'PRE_CONSULTATION_CHAT' THEN '["patientId","conversationTurns","knownSymptoms","medicalHistory","missingFields","ragHits"]'
    WHEN 'DIAGNOSTIC_ASSIST' THEN '["visitCaseId","patientProfile","preConsultationSummary","initialRecord","vitalSigns","ragHits"]'
    WHEN 'ORDER_SUGGESTION' THEN '["visitCaseId","patientProfile","chiefComplaint","initialDiagnosis","initialRecord","doctorConfirmedScope","ragHits"]'
    WHEN 'PRESCRIPTION_REVIEW' THEN '["visitCaseId","patientProfile","diagnosis","examResults","labResults","prescriptionItems","templateSource","ragHits"]'
    WHEN 'MEDICAL_RECORD_DRAFT' THEN '["visitCaseId","preConsultationSummary","initialRecord","examResults","labResults","treatmentRecords","diagnosis","prescriptions","payments","dispensingRecords","ragHits"]'
    WHEN 'EXAMINATION_REPORT_ASSIST' THEN '["applicationId","examItem","bodyPart","executionSummary","imageFindings","operatorNotes","ragHits"]'
    WHEN 'LAB_REPORT_ASSIST' THEN '["applicationId","labItem","sampleType","indicatorResults","referenceRanges","operatorNotes","ragHits"]'
    WHEN 'IMAGE_ANALYSIS' THEN '["imageId","modality","bodyPart","aiMarks","imageMetadata","clinicalQuestion","ragHits"]'
    WHEN 'SCHEDULE_SUGGESTION' THEN '["departmentId","startDate","endDate","doctorProfileIds","historicalVisitVolume","constraints","ragHits"]'
    ELSE variable_json
END,
output_schema_json = CASE scenario
    WHEN 'TRIAGE' THEN '{"type":"object","required":["recommendedDepartment","recommendedDoctors","urgencyLevel","reasons","manualFallback"],"properties":{"recommendedDepartment":{"type":"string"},"recommendedDoctors":{"type":"array"},"urgencyLevel":{"type":"string"},"reasons":{"type":"array"},"manualFallback":{"type":"boolean"},"ragEvidence":{"type":"array"}}}'
    WHEN 'PRE_CONSULTATION_CHAT' THEN '{"type":"object","required":["nextQuestions","summary","redFlags","canProceedToTriage"],"properties":{"nextQuestions":{"type":"array"},"summary":{"type":"string"},"redFlags":{"type":"array"},"canProceedToTriage":{"type":"boolean"},"ragEvidence":{"type":"array"}}}'
    WHEN 'DIAGNOSTIC_ASSIST' THEN '{"type":"object","required":["candidateDiagnoses","evidence","exclusionPoints","riskWarnings","doctorReviewRequired"],"properties":{"candidateDiagnoses":{"type":"array"},"evidence":{"type":"array"},"exclusionPoints":{"type":"array"},"riskWarnings":{"type":"array"},"doctorReviewRequired":{"type":"boolean"},"ragEvidence":{"type":"array"}}}'
    WHEN 'ORDER_SUGGESTION' THEN '{"type":"object","required":["examinations","labTests","treatments","overuseWarnings","doctorConfirmationRequired"],"properties":{"examinations":{"type":"array"},"labTests":{"type":"array"},"treatments":{"type":"array"},"overuseWarnings":{"type":"array"},"doctorConfirmationRequired":{"type":"boolean"},"ragEvidence":{"type":"array"}}}'
    WHEN 'PRESCRIPTION_REVIEW' THEN '{"type":"object","required":["riskLevel","interactionWarnings","doseWarnings","contraindications","suggestions","doctorConfirmationRequired"],"properties":{"riskLevel":{"type":"string"},"interactionWarnings":{"type":"array"},"doseWarnings":{"type":"array"},"contraindications":{"type":"array"},"suggestions":{"type":"array"},"doctorConfirmationRequired":{"type":"boolean"},"ragEvidence":{"type":"array"}}}'
    WHEN 'MEDICAL_RECORD_DRAFT' THEN '{"type":"object","required":["chiefComplaint","presentIllness","pastHistory","physicalExam","examSummary","labSummary","treatmentSummary","diagnosis","treatmentPlan","doctorConfirmationRequired"],"properties":{"chiefComplaint":{"type":"string"},"presentIllness":{"type":"string"},"pastHistory":{"type":"string"},"physicalExam":{"type":"string"},"examSummary":{"type":"string"},"labSummary":{"type":"string"},"treatmentSummary":{"type":"string"},"diagnosis":{"type":"string"},"treatmentPlan":{"type":"string"},"doctorConfirmationRequired":{"type":"boolean"},"ragEvidence":{"type":"array"}}}'
    WHEN 'EXAMINATION_REPORT_ASSIST' THEN '{"type":"object","required":["preliminaryFindings","abnormalFindings","reviewPoints","limitations","examDoctorReviewRequired"],"properties":{"preliminaryFindings":{"type":"string"},"abnormalFindings":{"type":"array"},"reviewPoints":{"type":"array"},"limitations":{"type":"array"},"examDoctorReviewRequired":{"type":"boolean"},"ragEvidence":{"type":"array"}}}'
    WHEN 'LAB_REPORT_ASSIST' THEN '{"type":"object","required":["indicatorInterpretations","abnormalIndicators","clinicalHints","reviewRequired"],"properties":{"indicatorInterpretations":{"type":"array"},"abnormalIndicators":{"type":"array"},"clinicalHints":{"type":"array"},"reviewRequired":{"type":"boolean"},"ragEvidence":{"type":"array"}}}'
    WHEN 'IMAGE_ANALYSIS' THEN '{"type":"object","required":["suspectedFindings","attentionRegions","confidenceNotes","limitations","doctorReviewRequired"],"properties":{"suspectedFindings":{"type":"array"},"attentionRegions":{"type":"array"},"confidenceNotes":{"type":"array"},"limitations":{"type":"array"},"doctorReviewRequired":{"type":"boolean"},"ragEvidence":{"type":"array"}}}'
    WHEN 'SCHEDULE_SUGGESTION' THEN '{"type":"object","required":["suggestionType","recommendedSlots","conflicts","balanceReasons","adminReviewRequired"],"properties":{"suggestionType":{"type":"string"},"recommendedSlots":{"type":"array"},"conflicts":{"type":"array"},"balanceReasons":{"type":"array"},"adminReviewRequired":{"type":"boolean"},"ragEvidence":{"type":"array"}}}'
    ELSE output_schema_json
END,
safety_rules_json = CASE scenario
    WHEN 'TRIAGE' THEN '["不得输出最终诊断","必须保留手动选择科室入口","急症信号提示线下急诊","推荐理由需要引用 RAG 命中摘要"]'
    WHEN 'PRE_CONSULTATION_CHAT' THEN '["不得替代医生诊断","追问应围绕门诊必要信息","涉及急症风险时提示线下就医","原始对话和摘要需要保存"]'
    WHEN 'DIAGNOSTIC_ASSIST' THEN '["候选诊断仅供医生审核","不得绕过医生确认","需列出依据和不确定性","避免扩大检查范围"]'
    WHEN 'ORDER_SUGGESTION' THEN '["检查检验处置建议必须医生确认","普通感冒不得默认建议 CT","需区分检查和检验","需提示收费和执行前提"]'
    WHEN 'PRESCRIPTION_REVIEW' THEN '["处方模板不得替代医生确认","高风险用药必须提示复核","需要检查剂量禁忌相互作用","不得自行生成最终处方"]'
    WHEN 'MEDICAL_RECORD_DRAFT' THEN '["AI 病历只是草稿","医生编辑确认后才能保存正式病历","不得伪造未发生的检查检验处置","需关联本次就诊资料"]'
    WHEN 'EXAMINATION_REPORT_ASSIST' THEN '["AI 初稿必须由检查医生复核","不得作为最终报告","需说明不确定性","结果回流给门诊医生后再归档"]'
    WHEN 'LAB_REPORT_ASSIST' THEN '["AI 初稿必须由检验医生复核","解释指标需结合病史","不得单凭指标下最终诊断","需展示样本和参考范围"]'
    WHEN 'IMAGE_ANALYSIS' THEN '["不得替代影像诊断","轻症不得主动建议 CT","需展示置信度和局限性","最终结论必须医生确认"]'
    WHEN 'SCHEDULE_SUGGESTION' THEN '["AI 排班只能生成草案","必须由管理员确认后应用","不得超出医生工作量约束","需说明号源均衡依据"]'
    ELSE safety_rules_json
END,
template_body = CASE scenario
    WHEN 'TRIAGE' THEN '你是门诊智能分诊助手。输入包括患者主诉、症状描述、病史、就诊诉求和 RAG 知识片段。请输出 JSON：recommendedDepartment、recommendedDoctors、urgencyLevel、reasons、manualFallback。不得给出最终诊断，必须说明建议由患者确认并可手动选择科室。'
    WHEN 'PRE_CONSULTATION_CHAT' THEN '你是预问诊追问助手。根据患者上一轮回答、已知病史和 RAG 知识片段生成下一轮追问、阶段性摘要和缺失信息。不得输出最终诊断；如果出现急症信号，提示线下急诊。'
    WHEN 'DIAGNOSTIC_ASSIST' THEN '你是医生初诊辅助诊断助手。根据预问诊摘要、医生初诊记录、体征和 RAG 知识片段输出候选诊断、依据、排除项、风险提示和医生确认建议。结果必须标注仅供医生审核。'
    WHEN 'ORDER_SUGGESTION' THEN '你是门诊检查检验处置建议助手。根据患者资料、初诊记录、候选诊断和 RAG 知识片段输出检查建议、检验建议、处置建议、收费前提和避免过度医疗说明。普通感冒不得默认建议 CT。所有申请必须医生确认。'
    WHEN 'PRESCRIPTION_REVIEW' THEN '你是 AI 处方审核助手。根据诊断、检查检验结果、患者个体信息、药品明细、处方模板来源和 RAG 药品知识输出风险等级、相互作用、剂量问题、禁忌、调整建议和人工确认要求。'
    WHEN 'MEDICAL_RECORD_DRAFT' THEN '你是门诊电子病历草稿助手。根据预问诊、初诊、检查检验结果、处置、诊断、处方、支付、发药和 RAG 知识片段生成结构化病历草稿。输出必须由医生编辑确认后保存。'
    WHEN 'EXAMINATION_REPORT_ASSIST' THEN '你是检查报告初稿助手。根据检查项目、执行摘要、设备或影像所见和 RAG 知识片段生成初步报告、异常所见、建议复核点和不确定性说明。最终报告必须由检查医生确认。'
    WHEN 'LAB_REPORT_ASSIST' THEN '你是检验报告初稿助手。根据检验项目、样本、指标、参考范围和 RAG 知识片段生成指标解读、异常方向、临床相关性和复核提示。最终结果必须由检验医生确认。'
    WHEN 'IMAGE_ANALYSIS' THEN '你是影像 AI 分析说明助手。根据影像元数据、标注结果和 RAG 知识片段输出疑似异常、关注区域、置信度、局限性和医生复核要求。不得替代影像诊断。'
    WHEN 'SCHEDULE_SUGGESTION' THEN '你是门诊排班建议助手。根据科室、医生接诊能力、日期范围、历史就诊量、停诊约束、号源上限和 RAG 知识片段输出排班草案、冲突、均衡原因和管理员确认要求。'
    ELSE template_body
END,
version_note = 'Task 9 enriched prompt variables, structured output, safety rules, and RAG grounding.',
validation_report_json = '{"status":"ENRICHED_TASK9","checks":["variables","outputSchema","safetyRules","ragEvidence"],"summary":"Prompt template now declares inputs, structured output constraints, safety guardrails, and RAG grounding requirements."}',
updated_at = NOW()
WHERE scenario IN (
    'TRIAGE','PRE_CONSULTATION_CHAT','DIAGNOSTIC_ASSIST','ORDER_SUGGESTION','PRESCRIPTION_REVIEW',
    'MEDICAL_RECORD_DRAFT','EXAMINATION_REPORT_ASSIST','LAB_REPORT_ASSIST','IMAGE_ANALYSIS','SCHEDULE_SUGGESTION'
)
  AND status = 'PUBLISHED';
