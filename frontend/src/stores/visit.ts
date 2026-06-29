import { computed } from "vue";
import { defineStore } from "pinia";
import { useWorkflowStore } from "./workflow";
import type { MedicalOrderDraft, VisitOverview } from "../types";

export const useVisitStore = defineStore("visit", () => {
  const workflow = useWorkflowStore();

  const visitCase = computed(() => workflow.visitCase);
  const recordHome = computed(() => workflow.recordHome);
  const visitOverviews = computed(() => workflow.visitOverviews);
  const orders = computed(() => workflow.orders);
  const examTasks = computed(() => workflow.examTasks);
  const labTasks = computed(() => workflow.labTasks);

  async function loadDoctorVisitOverviews() {
    return workflow.loadDoctorVisitOverviews();
  }

  async function selectDoctorVisit(overview: VisitOverview) {
    return workflow.selectDoctorVisit(overview);
  }

  async function loadVisitCase(registrationId?: number) {
    return workflow.loadVisitCase(registrationId);
  }

  async function loadVisitCaseById(visitCaseId: number) {
    return workflow.loadVisitCaseById(visitCaseId);
  }

  async function loadMedicalRecordHome(visitCaseId?: number) {
    return workflow.loadMedicalRecordHome(visitCaseId);
  }

  async function saveInitialRecord(data?: { chiefComplaint: string; presentIllness?: string; physicalExam?: string }) {
    return workflow.saveInitialRecord(data);
  }

  async function saveDiagnosisRecord(data: { diagnosisCode?: string; diagnosisName: string; primaryDiagnosis?: boolean }) {
    return workflow.saveDiagnosisRecord(data);
  }

  async function createOrder(orderType: "EXAMINATION" | "LAB_TEST" | "TREATMENT", draft: MedicalOrderDraft) {
    return workflow.createOrder(orderType, draft);
  }

  async function refreshTasks() {
    return workflow.refreshTasks();
  }

  return {
    visitCase,
    recordHome,
    visitOverviews,
    orders,
    examTasks,
    labTasks,
    loadDoctorVisitOverviews,
    selectDoctorVisit,
    loadVisitCase,
    loadVisitCaseById,
    loadMedicalRecordHome,
    saveInitialRecord,
    saveDiagnosisRecord,
    createOrder,
    refreshTasks
  };
});
