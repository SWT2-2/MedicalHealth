import { computed } from "vue";
import { defineStore } from "pinia";
import { useAuthStore } from "./auth";
import { useWorkflowStore } from "./workflow";
import type { PatientDraft, RoleCode } from "../types";

export const useUserStore = defineStore("user", () => {
  const auth = useAuthStore();
  const workflow = useWorkflowStore();

  const loggedIn = computed(() => auth.loggedIn);
  const activeRole = computed<RoleCode>(() => auth.role);
  const displayName = computed(() => auth.displayName);
  const patient = computed<PatientDraft>(() => workflow.patient);
  const patientProfile = computed(() => workflow.patientProfile);

  async function refreshPatientProfile(token?: string) {
    return workflow.loadPatientProfile(token);
  }

  async function updatePatientProfile(data: Partial<PatientDraft>) {
    return workflow.updatePatientProfile(data);
  }

  function logout() {
    auth.logout();
    workflow.resetPatient();
  }

  return {
    loggedIn,
    activeRole,
    displayName,
    patient,
    patientProfile,
    refreshPatientProfile,
    updatePatientProfile,
    logout
  };
});
