import type {
  ArchiveIssue, MedicalRecordAgentContent, MedicalRecordArchiveStatus,
  MedicalRecordConfirmResponse, MedicalRecordReadback, RecordField, ServerRecordContent
} from "../../types";

export const fieldLabels: Record<RecordField, string> = {
  chiefComplaint: "主诉", presentIllness: "现病史", pastHistory: "既往史", physicalExam: "体格检查",
  auxiliaryExamSummary: "检查/检验摘要", treatmentSummary: "处置摘要", diagnosis: "诊断结论", treatmentAdvice: "处理意见"
};
export const fields = Object.keys(fieldLabels) as RecordField[];
export const mandatory = (key: RecordField) => key === "chiefComplaint" || key === "diagnosis";

// 缺省字段和 null 均可补录；空对象、未知结构不能当成八项全空的真实草稿。
export function parseContent(raw: ServerRecordContent | undefined): MedicalRecordAgentContent | null {
  if (!raw || typeof raw !== "object" || Array.isArray(raw) || !fields.some(key => key in raw)) return null;
  const result = {} as MedicalRecordAgentContent;
  for (const key of fields) {
    const value = raw[key];
    if (value != null && typeof value !== "string") return null;
    result[key] = value?.trim() || "";
  }
  return result;
}

export function revisions(original: MedicalRecordAgentContent, final: MedicalRecordAgentContent) {
  const content: Partial<MedicalRecordAgentContent> = {};
  const clearFields: RecordField[] = [];
  for (const key of fields) {
    const value = final[key].trim();
    if (!value && mandatory(key)) throw new Error(`${fieldLabels[key]}不能为空`);
    if (value === original[key]) continue;
    if (value) content[key] = value;
    else clearFields.push(key);
  }
  return {
    ...(Object.keys(content).length ? { content } : {}),
    ...(clearFields.length ? { clearFields } : {})
  };
}

export function issueText(issue: ArchiveIssue) {
  return (typeof issue === "string" ? issue.trim() : issue?.message?.trim() || issue?.code?.trim()) || "详情暂缺，请核实";
}

export function confirmState(response: MedicalRecordConfirmResponse, visitCaseId: number) {
  const data = response.structuredData;
  if (data?.visitCaseId !== visitCaseId || !data.recordId || !data.recordNo?.trim()) return "unknown";
  if (response.stage === "MEDICAL_RECORD_ARCHIVED" && data.status === "ARCHIVED" && data.archived === true
    && data.archiveNo?.trim() && !response.pendingAction && !data.blocking?.length) return "archived";
  if (response.stage === "MEDICAL_RECORD_SAVED_PENDING_ARCHIVE" && data.status === "SAVED_PENDING_ARCHIVE"
    && data.archived === false) return "saved";
  return "unknown";
}

export function readbackState(status?: MedicalRecordArchiveStatus) {
  if (!status) return "unknown";
  if (status.archiveStatus && !["CHECKED", "ARCHIVED"].includes(status.archiveStatus)) return "unknown";
  if (status.recordConfirmed === false && !status.recordId && !status.recordNo && status.archiveStatus !== "ARCHIVED") return "empty";
  if (!status.recordConfirmed || !status.recordId || !status.recordNo?.trim()) return "unknown";
  if (status.archiveStatus === "ARCHIVED") {
    return status.archiveNo?.trim() && (!status.recordStatus || status.recordStatus === "ARCHIVED") ? "archived" : "unknown";
  }
  if (status.recordStatus === "ARCHIVED") return "unknown";
  return "saved";
}

export function verifiedState(snapshot: MedicalRecordReadback | undefined, visitCaseId: number) {
  const status = snapshot?.status;
  const record = snapshot?.record;
  if (status?.visitCaseId !== visitCaseId) return "unknown";
  const state = readbackState(status);
  if (state === "empty" && !record) return "empty";
  if (!record || record.visitCaseId !== visitCaseId || !parseContent(record) || status.recordId !== record.id
    || status.recordNo !== record.recordNo || status.recordVersion == null || status.recordVersion !== record.version
    || (record.status && status.recordStatus !== record.status)) return "unknown";
  return state;
}
