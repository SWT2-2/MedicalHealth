<script setup lang="ts">
import { computed } from "vue";
import { useRoute } from "vue-router";
import { Grid } from "@element-plus/icons-vue";
import { findMenu } from "../config/menu";
import CashierRegistration from "../components/workspaces/CashierRegistration.vue";
import BillingWorkspace from "../components/workspaces/BillingWorkspace.vue";
import DoctorQueue from "../components/workspaces/DoctorQueue.vue";
import DoctorRecord from "../components/workspaces/DoctorRecord.vue";
import DoctorOrder from "../components/workspaces/DoctorOrder.vue";
import DoctorResults from "../components/workspaces/DoctorResults.vue";
import DoctorPrescription from "../components/workspaces/DoctorPrescription.vue";
import TechWorkspace from "../components/workspaces/TechWorkspace.vue";
import PharmacyWorkspace from "../components/workspaces/PharmacyWorkspace.vue";
import TreatmentWorkspace from "../components/workspaces/TreatmentWorkspace.vue";
import CatalogWorkspace from "../components/workspaces/CatalogWorkspace.vue";
import AiWorkspace from "../components/workspaces/AiWorkspace.vue";
import OpsWorkspace from "../components/workspaces/OpsWorkspace.vue";
import PatientPortal from "../components/workspaces/PatientPortal.vue";

const route = useRoute();
const menu = computed(() => findMenu(String(route.meta.menuKey || "cashier-register")));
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
          <p class="muted">{{ menu.group }} · {{ menu.role }}</p>
        </div>
      </div>
    </section>

    <PatientPortal v-if="menu.kind === 'patient-portal'" :key="menu.key" />
    <CashierRegistration v-else-if="menu.kind === 'cashier-registration'" :key="menu.key" />
    <BillingWorkspace v-else-if="menu.kind === 'cashier-billing'" :key="menu.key" :mode="menu.key" />
    <DoctorQueue v-else-if="menu.kind === 'doctor-queue'" :key="menu.key" :mode="menu.key" />
    <DoctorRecord v-else-if="menu.kind === 'doctor-record'" :key="menu.key" :mode="menu.key" />
    <DoctorOrder v-else-if="menu.kind === 'doctor-order'" :key="menu.key" :order-type="menu.orderType || 'EXAMINATION'" />
    <DoctorResults v-else-if="menu.kind === 'doctor-results'" :key="menu.key" :mode="menu.serviceMode || 'EXAMINATION'" />
    <DoctorPrescription v-else-if="menu.kind === 'doctor-prescription'" :key="menu.key" />
    <TechWorkspace v-else-if="menu.kind === 'tech-workspace'" :key="menu.key" :mode="menu.serviceMode || 'EXAMINATION'" :page-key="menu.key" />
    <PharmacyWorkspace v-else-if="menu.kind === 'pharmacy-workspace'" :key="menu.key" :page-key="menu.key" />
    <TreatmentWorkspace v-else-if="menu.kind === 'treatment-workspace'" :key="menu.key" :page-key="menu.key" />
    <CatalogWorkspace v-else-if="menu.kind === 'catalog-workspace'" :key="menu.key" :mode="menu.serviceMode" />
    <AiWorkspace v-else-if="menu.kind === 'ai-workspace'" :key="menu.key" :mode="menu.serviceMode" />
    <OpsWorkspace v-else-if="menu.kind === 'ops-workspace'" :key="menu.key" />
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
