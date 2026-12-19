import { expect, it } from "vitest";
import type { MedicalRecordConfirmResponse } from "../../types";
import { confirmState, fields, issueText, parseContent, readbackState, revisions } from "./medicalRecordResponse";

it("区分可补录的全空、部分草稿和损坏的正文", () => {
  const empty = parseContent(Object.fromEntries(fields.map(key => [key, null])));
  expect(Object.values(empty!)).toEqual(Array(8).fill(""));
  expect(parseContent({ chiefComplaint: "主诉 A", diagnosis: "诊断 B" })).toEqual({ ...empty, chiefComplaint: "主诉 A", diagnosis: "诊断 B" });
  expect(parseContent(undefined)).toBeNull();
  expect(parseContent({})).toBeNull();
  expect([{ message: "报告未完成", code: "WAIT" }, { code: "WAIT" }, {}].map(issueText)).toEqual(["报告未完成", "WAIT", "详情暂缺，请核实"]);
});

it("只提交修改和明确清除项，拒绝清空主诉或诊断", () => {
  const initial = parseContent({ chiefComplaint: "主诉 A", diagnosis: "诊断 B", treatmentSummary: "处置" })!;
  expect(revisions(initial, { ...initial, diagnosis: "修订", treatmentSummary: " " })).toEqual({
    content: { diagnosis: "修订" }, clearFields: ["treatmentSummary"]
  });
  for (const key of ["chiefComplaint", "diagnosis"]) expect(() => revisions(initial, { ...initial, [key]: " " })).toThrow();
});

it("验证正式病历标识、阶段和状态；检查后预分配归档号不代表已归档", () => {
  const data = { visitCaseId: 2, recordId: 10, recordNo: "MR", archiveNo: "AR", archived: true, status: "ARCHIVED", savedNow: true, blocking: [], warnings: [] };
  const result: MedicalRecordConfirmResponse = { recordId: 99, stage: "MEDICAL_RECORD_ARCHIVED", structuredData: data,
    scenario: "MEDICAL_RECORD_ASSISTANT", reply: "", toolCalls: [], ragHits: [], mode: "DIRECT_TOOL" };
  expect(confirmState(result, 2)).toBe("archived");
  for (const change of [{ recordId: 0 }, { recordNo: "" }, { archiveNo: " " }, { status: "CHECKED" }, { archived: false }]) {
    expect(confirmState({ ...result, structuredData: { ...data, ...change } }, 2)).toBe("unknown");
  }
  expect(confirmState({ ...result, stage: "OTHER" }, 2)).toBe("unknown");
  expect(confirmState({ ...result, stage: "MEDICAL_RECORD_SAVED_PENDING_ARCHIVE", structuredData: { ...data, status: "SAVED_PENDING_ARCHIVE", archived: false } }, 2)).toBe("saved");
  expect(readbackState({ ...data, recordConfirmed: true, archiveStatus: "CHECKED", externalBlocking: [] })).toBe("saved");
});
