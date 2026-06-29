import { computed } from "vue";
import { defineStore } from "pinia";
import { prescriptionApi } from "../api/services";
import { useWorkflowStore } from "./workflow";
import type { PrescriptionItemDraft } from "../types";

export const usePrescriptionStore = defineStore("prescription", () => {
  const workflow = useWorkflowStore();

  const current = computed(() => workflow.prescription);
  const list = computed(() => workflow.prescriptions);
  const aiReview = computed(() => workflow.prescriptionAiReview);

  async function create(items: PrescriptionItemDraft[]) {
    return workflow.createPrescription(items);
  }

  async function generateAiReview() {
    return workflow.generatePrescriptionAiReview();
  }

  async function confirm(manualOverrideReason?: string) {
    return workflow.confirmReviewedPrescription(manualOverrideReason);
  }

  async function withdraw(reason?: string) {
    return workflow.withdrawPrescription(reason);
  }

  async function refreshDoctorHistory(params: Record<string, any> = {}) {
    workflow.prescriptions = await prescriptionApi.doctorHistory(params);
    workflow.prescription = workflow.prescriptions[0] || workflow.prescription;
    workflow.prescriptionAiReview = workflow.prescription?.aiReview || workflow.prescriptionAiReview;
    return workflow.prescriptions;
  }

  async function refreshMine(token?: string) {
    workflow.prescriptions = await prescriptionApi.mine(token || workflow.patientToken);
    workflow.prescription = workflow.prescriptions[0] || workflow.prescription;
    return workflow.prescriptions;
  }

  return {
    current,
    list,
    aiReview,
    create,
    generateAiReview,
    confirm,
    withdraw,
    refreshDoctorHistory,
    refreshMine
  };
});
