import { computed } from "vue";
import { defineStore } from "pinia";
import { registrationApi } from "../api/services";
import { useWorkflowStore } from "./workflow";
import type { RegistrationRecord } from "../types";

export const useRegistrationStore = defineStore("registration", () => {
  const workflow = useWorkflowStore();

  const patient = computed(() => workflow.patient);
  const schedules = computed(() => workflow.schedules);
  const selectedSchedule = computed(() => workflow.selectedSchedule);
  const registrations = computed(() => workflow.registrations);
  const currentRegistration = computed(() => workflow.registration);

  async function loadSchedules(useRecommendation = true, doctorProfileId?: number) {
    return workflow.loadSchedules(useRecommendation, doctorProfileId);
  }

  function selectRegistration(registration: RegistrationRecord) {
    workflow.registration = registration;
  }

  async function createPatientRegistration() {
    return workflow.createRegistration(false);
  }

  async function createCashierRegistration() {
    return workflow.createRegistration(true);
  }

  async function refreshMine() {
    return workflow.refreshPatientRegistrations();
  }

  async function cancel(registration: RegistrationRecord, reason?: string) {
    return workflow.cancelPatientRegistration(registration, reason);
  }

  async function listStaffSide() {
    workflow.registrations = await registrationApi.list();
    return workflow.registrations;
  }

  return {
    patient,
    schedules,
    selectedSchedule,
    registrations,
    currentRegistration,
    loadSchedules,
    selectRegistration,
    createPatientRegistration,
    createCashierRegistration,
    refreshMine,
    cancel,
    listStaffSide
  };
});
