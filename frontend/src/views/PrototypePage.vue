<script setup lang="ts">
import { computed, defineAsyncComponent } from "vue";
import { useRoute } from "vue-router";
import { findMenu } from "../config/menu";

const PatientPortal = defineAsyncComponent(() => import("../components/workspaces/PatientPortal.vue"));
const CashierRegistration = defineAsyncComponent(() => import("../components/workspaces/CashierRegistration.vue"));
const BillingWorkspace = defineAsyncComponent(() => import("../components/workspaces/BillingWorkspace.vue"));
const DoctorQueue = defineAsyncComponent(() => import("../components/workspaces/DoctorQueue.vue"));
const DoctorRecord = defineAsyncComponent(() => import("../components/workspaces/DoctorRecord.vue"));
const DoctorOrder = defineAsyncComponent(() => import("../components/workspaces/DoctorOrder.vue"));
const DoctorResults = defineAsyncComponent(() => import("../components/workspaces/DoctorResults.vue"));
const DoctorPrescription = defineAsyncComponent(() => import("../components/workspaces/DoctorPrescription.vue"));
const TechWorkspace = defineAsyncComponent(() => import("../components/workspaces/TechWorkspace.vue"));
const PharmacyWorkspace = defineAsyncComponent(() => import("../components/workspaces/PharmacyWorkspace.vue"));
const TreatmentWorkspace = defineAsyncComponent(() => import("../components/workspaces/TreatmentWorkspace.vue"));
const CatalogWorkspace = defineAsyncComponent(() => import("../components/workspaces/CatalogWorkspace.vue"));
const AiWorkspace = defineAsyncComponent(() => import("../components/workspaces/AiWorkspace.vue"));
const OpsWorkspace = defineAsyncComponent(() => import("../components/workspaces/OpsWorkspace.vue"));
const AiOpsDashboard = defineAsyncComponent(() => import("../components/workspaces/AiOpsDashboard.vue"));
const AdminHospitalTwinDashboard = defineAsyncComponent(() => import("../components/workspaces/AdminHospitalTwinDashboard.vue"));

const route = useRoute();
const menu = computed(() => findMenu(String(route.meta.menuKey || "cashier-register")));
const workspaceProps = computed(() => {
  if (menu.value.kind === "doctor-order") {
    return { orderType: menu.value.orderType || "EXAMINATION" };
  }
  if (menu.value.kind === "cashier-billing") {
    return { mode: menu.value.key, pageKey: menu.value.key };
  }
  if (menu.value.kind === "doctor-results" || menu.value.kind === "tech-workspace" || menu.value.kind === "pharmacy-workspace" || menu.value.kind === "treatment-workspace" || menu.value.kind === "catalog-workspace" || menu.value.kind === "ai-workspace") {
    return { mode: menu.value.serviceMode || "EXAMINATION", pageKey: menu.value.key };
  }
  if (menu.value.kind === "doctor-queue" || menu.value.kind === "doctor-record") {
    return { mode: menu.value.key };
  }
  if (menu.value.kind === "cashier-registration") {
    return {};
  }
  return {};
});

const workspaceComponent = computed(() => {
  switch (menu.value.kind) {
    case "patient-portal":
      return PatientPortal;
    case "cashier-registration":
      return CashierRegistration;
    case "cashier-billing":
      return BillingWorkspace;
    case "doctor-queue":
      return DoctorQueue;
    case "doctor-record":
      return DoctorRecord;
    case "doctor-order":
      return DoctorOrder;
    case "doctor-results":
      return DoctorResults;
    case "doctor-prescription":
      return DoctorPrescription;
    case "tech-workspace":
      return TechWorkspace;
    case "pharmacy-workspace":
      return PharmacyWorkspace;
    case "treatment-workspace":
      return TreatmentWorkspace;
    case "catalog-workspace":
      return CatalogWorkspace;
    case "ai-workspace":
      return AiWorkspace;
    case "ops-workspace":
      return OpsWorkspace;
    case "ai-ops-dashboard":
      return AiOpsDashboard;
    case "hospital-twin-dashboard":
      return AdminHospitalTwinDashboard;
    default:
      return PatientPortal;
  }
});
</script>

<template>
  <div class="page">
    <component :is="workspaceComponent" :key="menu.key" v-bind="workspaceProps" />
  </div>
</template>
