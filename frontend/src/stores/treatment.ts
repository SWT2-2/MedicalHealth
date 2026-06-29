import { computed } from "vue";
import { defineStore } from "pinia";
import { treatmentApi } from "../api/services";
import { useWorkflowStore } from "./workflow";

export const useTreatmentStore = defineStore("treatment", () => {
  const workflow = useWorkflowStore();

  const tasks = computed(() => workflow.treatmentTasks);
  const selectedTask = computed(() => workflow.selectedTreatmentTask);

  async function refresh() {
    return workflow.refreshTreatmentTasks();
  }

  async function refreshMine(token?: string) {
    workflow.treatmentTasks = await treatmentApi.mine(token || workflow.patientToken);
    return workflow.treatmentTasks;
  }

  async function accept(id: number) {
    return treatmentApi.accept(id);
  }

  async function start(id: number) {
    return treatmentApi.start(id);
  }

  async function record(id: number, data: any) {
    return treatmentApi.record(id, data);
  }

  async function complete(id: number, data: any) {
    return treatmentApi.complete(id, data);
  }

  async function manualReview(id: number, data: any) {
    return treatmentApi.manualReview(id, data);
  }

  return {
    tasks,
    selectedTask,
    refresh,
    refreshMine,
    accept,
    start,
    record,
    complete,
    manualReview
  };
});
