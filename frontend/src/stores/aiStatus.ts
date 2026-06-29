import { computed } from "vue";
import { defineStore } from "pinia";
import { aiApi } from "../api/services";
import { useWorkflowStore } from "./workflow";

export const useAiStatusStore = defineStore("ai-status", () => {
  const workflow = useWorkflowStore();

  const triage = computed(() => workflow.triage);
  const patientStreamText = computed(() => workflow.patientStreamText);
  const aiRecords = computed(() => workflow.aiRecords);
  const promptTemplates = computed(() => workflow.promptTemplates);
  const knowledgeDocs = computed(() => workflow.knowledgeDocs);
  const prescriptionAiReview = computed(() => workflow.prescriptionAiReview);

  async function triageConsult(input?: {
    chiefComplaint: string;
    symptomDescription: string;
    medicalHistory: string;
    visitPurpose: string;
  }) {
    return workflow.triageConsult(input);
  }

  async function createAiSuggestionDraft(content: Record<string, any>, suggestionType: "DIAGNOSIS" | "MEDICAL_ORDER" = "DIAGNOSIS") {
    return workflow.createAiSuggestionDraft(content, suggestionType);
  }

  async function loadAiResources() {
    return workflow.loadAiResources();
  }

  async function runStreamDemo() {
    return workflow.runStreamDemo();
  }

  async function runPatientStreamDemo() {
    return workflow.runPatientStreamDemo();
  }

  async function cancelPatientStreamDemo(reason?: string) {
    return workflow.cancelPatientStreamDemo(reason);
  }

  async function queryRag(data: any) {
    return aiApi.rag(data);
  }

  async function records(params: Record<string, any> = {}) {
    workflow.aiRecords = await aiApi.records(params);
    return workflow.aiRecords;
  }

  return {
    triage,
    patientStreamText,
    aiRecords,
    promptTemplates,
    knowledgeDocs,
    prescriptionAiReview,
    triageConsult,
    createAiSuggestionDraft,
    loadAiResources,
    runStreamDemo,
    runPatientStreamDemo,
    cancelPatientStreamDemo,
    queryRag,
    records
  };
});
