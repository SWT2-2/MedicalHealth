import { flushPromises, mount } from "@vue/test-utils";
import ElementPlus, { ElSelect } from "element-plus";
import { afterEach, expect, it, vi } from "vitest";
import type { MedicalRecordReadback, VisitCase } from "../../types";
import { aiAgentApi } from "../../api/services";
import MedicalRecordAgentPanel from "./MedicalRecordAgentPanel.vue";
import { fields, parseContent } from "./medicalRecordResponse";

vi.mock("../../api/services", () => ({ aiAgentApi: {
  medicalRecordRules: vi.fn(async () => [{ ruleCode: "FOLLOW_UP_VISIT", name: "复诊", version: "v1" }]),
  medicalRecordAssist: vi.fn(), medicalRecordConfirm: vi.fn()
} }));
const assist = vi.mocked(aiAgentApi.medicalRecordAssist);
const confirm = vi.mocked(aiAgentApi.medicalRecordConfirm);
const visit = { id: 12, doctorStaffId: 2, visitNo: "V12" } as VisitCase;
const form = parseContent({ chiefComplaint: "主诉", diagnosis: "人工诊断" })!;
const base = { scenario: "MEDICAL_RECORD_ASSISTANT", recordId: 77, reply: "", mode: "DIRECT_TOOL", toolCalls: [], ragHits: [] };
const pendingAction = { actionType: "SAVE_AND_ARCHIVE_RECORD" as const, pendingActionId: "create", confirmationToken: "demo", expiresAt: "", payloadSummary: "" };
const followUp = { ...pendingAction, actionType: "ARCHIVE_EXISTING_RECORD" as const, pendingActionId: "resume" };
const data = { visitCaseId: 12, recordId: 4, recordVersion: 0, recordNo: "MR4", archiveNo: "AR1", warnings: [] };
const saved = { status: { ...data, recordConfirmed: true, archiveStatus: "CHECKED", externalBlocking: [{ message: "报告未完成" }] },
  record: { ...form, id: 4, visitCaseId: 12, recordNo: "MR4", version: 0 }, homeUpdated: true };
const generated = { ...base, stage: "MEDICAL_RECORD_ASSIST", pendingAction,
  structuredData: { visitCaseId: 12, medicalRecordContent: { ...form, diagnosis: "助手诊断", treatmentSummary: "摘要" } } };

function panel() {
  const refresh = vi.fn<(id: number) => Promise<MedicalRecordReadback>>();
  const wrapper = mount(MedicalRecordAgentPanel, {
    props: { visit, form, disabled: false, archived: false, snapshot: { homeUpdated: true }, refresh },
    global: { plugins: [ElementPlus], stubs: { ElDialog: { template: '<div><slot/><slot name="footer"/></div>' } } }
  });
  const button = (label: string) => wrapper.findAll("button").find(item => item.text() === label)!;
  async function click(label: string) { await button(label).trigger("click"); await flushPromises(); }
  return { wrapper, refresh, button, click };
}
afterEach(() => vi.clearAllMocks());

it("自动匹配不传规则，冲突经选择确认；全空草稿可补录，正文缺失禁止保存", async () => {
  const { wrapper, click, button } = panel();
  assist.mockResolvedValueOnce({ ...base, stage: "MEDICAL_RECORD_RULE_REVIEW", reply: "请确认规则", structuredData: { visitCaseId: 12, suggestedRuleCode: "FOLLOW_UP_VISIT" } })
    .mockResolvedValueOnce({ ...generated, structuredData: { visitCaseId: 12, medicalRecordContent: Object.fromEntries(fields.map(key => [key, null])),
      missingFields: ["physicalExam"], archivePreview: { available: true, ...saved.status, recordConfirmed: false } } })
    .mockResolvedValueOnce({ ...generated, structuredData: { visitCaseId: 12 } });
  await click("生成草稿");
  expect(assist.mock.calls[0]![0]).not.toHaveProperty("clinicalRuleCode");
  expect(wrapper.text()).toContain("请确认规则");
  wrapper.getComponent(ElSelect).vm.$emit("update:modelValue", "FOLLOW_UP_VISIT");
  await flushPromises();
  await click("确认规则并继续");
  expect(assist.mock.calls[1]![0]).toMatchObject({ clinicalRuleCode: "FOLLOW_UP_VISIT", ruleConfirmed: true });
  expect(wrapper.findAll("textarea")).toHaveLength(8);
  expect(wrapper.text()).toContain("报告未完成");
  expect(wrapper.text()).toContain("待补录：主诉、诊断结论、体格检查");
  expect(button("复核并保存归档").element.disabled).toBe(true);
  await click("重新生成草稿");
  expect(wrapper.text()).toContain("正文缺失");
  expect(button("复核并保存归档")).toBeUndefined();
  wrapper.unmount();
});

it("取消回填不改主表单，最终版手工选诊断、删摘要；续接只发送待办", async () => {
  const { wrapper, click, button, refresh } = panel();
  assist.mockResolvedValueOnce(generated);
  confirm.mockResolvedValueOnce({ ...base, stage: "MEDICAL_RECORD_SAVED_PENDING_ARCHIVE", pendingAction: followUp,
    structuredData: { ...data, archived: false, savedNow: true, status: "SAVED_PENDING_ARCHIVE", blocking: saved.status.externalBlocking } });
  refresh.mockImplementation(async () => { await wrapper.setProps({ snapshot: saved }); return saved; });
  await click("生成草稿");
  await click("对比并回填主表单");
  expect(wrapper.find('[name="diagnosis"][value="clear"]').exists()).toBe(false);
  await click("取消");
  expect(wrapper.emitted("apply-draft")).toBeUndefined();
  await wrapper.findAll("textarea")[5]!.setValue("");
  await click("复核并保存归档");
  expect(button("确认保存并归档").element.disabled).toBe(true);
  await wrapper.get('[name="diagnosis"][value="form"]').setValue();
  await click("确认保存并归档");
  expect(confirm).toHaveBeenCalledWith({ pendingActionId: "create", confirmationToken: "demo", content: { diagnosis: "人工诊断" }, clearFields: ["treatmentSummary"] });
  expect(wrapper.emitted("saved")).toHaveLength(1);
  expect(wrapper.emitted("archived")).toBeUndefined();
  expect(wrapper.text()).toContain("尚未归档");
  expect(wrapper.findAll("textarea")).toHaveLength(0);
  await click("核对并继续归档");
  confirm.mockRejectedValueOnce(new Error("timeout"));
  refresh.mockRejectedValueOnce(new Error("timeout"));
  const submit = button("确认继续归档");
  await Promise.all([submit.trigger("click"), submit.trigger("click")]);
  await flushPromises();
  expect(confirm).toHaveBeenCalledTimes(2);
  expect(confirm).toHaveBeenLastCalledWith({ pendingActionId: "resume", confirmationToken: "demo" });
  expect(refresh).toHaveBeenCalledTimes(2);
  expect(wrapper.text()).toContain("结果待核实");
  expect(wrapper.emitted("archived")).toBeUndefined();
  wrapper.unmount();
});

it("切换就诊后丢弃上一就诊的迟到草稿与待办", async () => {
  const { wrapper, click } = panel();
  let resolve!: (value: typeof generated) => void;
  assist.mockReturnValueOnce(new Promise(done => { resolve = done; }));
  await click("生成草稿");
  await wrapper.setProps({ visit: { ...visit, id: 13, visitNo: "V13" } });
  resolve(generated);
  await flushPromises();
  expect(wrapper.text()).toContain("V13");
  expect(wrapper.findAll("textarea")).toHaveLength(0);
  expect(wrapper.text()).not.toContain("复核并保存归档");
  wrapper.unmount();
});

it("已有病历仅展示正式回读，续接响应丢失后通过只读查询核实结果", async () => {
  const { wrapper, click, refresh } = panel();
  await wrapper.setProps({ snapshot: saved });
  assist.mockResolvedValueOnce({ ...generated, pendingAction: followUp,
    structuredData: { ...generated.structuredData, archivePreview: { available: true, ...saved.status } } });
  refresh.mockResolvedValueOnce(saved);
  await click("重新核对正式病历");
  expect(wrapper.text()).toContain("人工诊断");
  expect(wrapper.text()).not.toContain("助手诊断");
  expect(wrapper.findAll("textarea")).toHaveLength(0);
  await click("核对并继续归档");
  confirm.mockRejectedValueOnce(new Error("timeout"));
  const archived = { ...saved, status: { ...saved.status, archiveStatus: "ARCHIVED", externalBlocking: [] } };
  refresh.mockImplementationOnce(async () => { await wrapper.setProps({ snapshot: archived, archived: true }); return archived; });
  await click("确认继续归档");
  expect(wrapper.emitted("archived")).toHaveLength(1);
  expect(wrapper.text()).toContain("归档号 AR1");
  expect(wrapper.text()).not.toContain("继续归档");
  expect(confirm).toHaveBeenCalledTimes(1);
  wrapper.unmount();
});

it("规则接口失败且病历已保存待归档时，ruleReview 提供兜底选项并可确认继续", async () => {
  vi.mocked(aiAgentApi.medicalRecordRules).mockRejectedValueOnce(new Error("rules offline"));
  const { wrapper, click, refresh } = panel();
  await wrapper.setProps({ snapshot: saved });
  assist.mockResolvedValueOnce({ ...base, stage: "MEDICAL_RECORD_RULE_REVIEW", reply: "请确认规则",
    structuredData: { visitCaseId: 12, selectedRuleCode: "OUTPATIENT_FIRST_VISIT", suggestedRuleCode: "FOLLOW_UP_VISIT" } })
    .mockResolvedValueOnce({ ...generated, pendingAction: followUp,
      structuredData: { ...generated.structuredData, archivePreview: { available: true, ...saved.status } } });
  refresh.mockResolvedValueOnce(saved);
  await flushPromises();
  expect(wrapper.text()).toContain("规则列表不可用");
  await click("重新核对正式病历");
  expect(assist.mock.calls[0]![0]).not.toHaveProperty("clinicalRuleCode");
  expect(wrapper.text()).toContain("请确认规则");
  expect(wrapper.text()).toContain("规则列表不可用");
  const select = wrapper.getComponent(ElSelect);
  await select.find(".el-select__wrapper").trigger("click");
  await flushPromises();
  expect(document.body.textContent).toContain("门诊初诊诊疗规则");
  expect(document.body.textContent).toContain("门诊复诊诊疗规则");
  select.vm.$emit("update:modelValue", "FOLLOW_UP_VISIT");
  await flushPromises();
  await click("确认规则并继续");
  expect(assist.mock.calls[1]![0]).toMatchObject({ clinicalRuleCode: "FOLLOW_UP_VISIT", ruleConfirmed: true });
  wrapper.unmount();
});

it("已归档态下的 ruleReview 只展示只读引导，不出现请在上方选择的死路提示", async () => {
  const { wrapper, click } = panel();
  assist.mockResolvedValueOnce({ ...base, stage: "MEDICAL_RECORD_RULE_REVIEW", reply: "请确认规则",
    structuredData: { visitCaseId: 12, selectedRuleCode: "OUTPATIENT_FIRST_VISIT", suggestedRuleCode: "FOLLOW_UP_VISIT" } });
  await click("生成草稿");
  expect(wrapper.text()).toContain("请确认规则");
  await wrapper.setProps({ archived: true });
  expect(wrapper.text()).toContain("病案已归档，无需确认规则，请点击上方只读回查核对正式病历");
  expect(wrapper.text()).not.toContain("请在上方选择");
  expect(wrapper.findComponent(ElSelect).exists()).toBe(false);
  wrapper.unmount();
});
