<script setup lang="ts">
import { computed, defineAsyncComponent } from "vue";
import { useRoute } from "vue-router";
import { Grid } from "@element-plus/icons-vue";
import { findMenu, roleOptions } from "../config/menu";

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

const route = useRoute();
const menu = computed(() => findMenu(String(route.meta.menuKey || "cashier-register")));
const menuRoleLabel = computed(() => roleOptions.find((item) => item.code === menu.value.role)?.label || menu.value.role);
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
    default:
      return PatientPortal;
  }
});
</script>

<template>
  <div class="page">
    <section v-if="menu.kind !== 'patient-portal'" class="page-head surface">
      <div class="page-head-left">
        <div class="page-icon">
          <el-icon><Grid /></el-icon>
        </div>
        <div>
          <h1>{{ menu.title }}</h1>
          <p class="muted">{{ menu.group }} · {{ menuRoleLabel }}</p>
        </div>
      </div>
    </section>

    <component :is="workspaceComponent" :key="menu.key" v-bind="workspaceProps" />
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 18px;
  overflow: hidden;
  position: relative;
}

.page-head::after {
  content: "";
  position: absolute;
  inset: 0 0 auto auto;
  width: 260px;
  height: 120px;
  background: radial-gradient(circle, rgba(47, 155, 124, 0.12), transparent 68%);
  pointer-events: none;
}

.page-head-left {
  display: flex;
  align-items: center;
  gap: 14px;
  min-width: 0;
}

.page-icon {
  display: inline-grid;
  place-items: center;
  flex: 0 0 auto;
  width: 46px;
  height: 46px;
  border-radius: 14px;
  background: linear-gradient(135deg, #e4f5f5, #edf7ff);
  color: var(--brand);
  box-shadow: 0 10px 22px rgba(31, 122, 168, 0.12);
}

.page-head h1 {
  margin: 0 0 4px;
  font-size: 23px;
  letter-spacing: 0;
}

.page-head p {
  margin: 0;
}
</style>
