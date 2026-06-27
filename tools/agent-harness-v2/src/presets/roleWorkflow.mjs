import { adminModule } from "../modules/admin.mjs";
import { antiFakeSuccessModule } from "../modules/antiFakeSuccess.mjs";
import { billingModule } from "../modules/billing.mjs";
import { doctorModule } from "../modules/doctor.mjs";
import { executionModule } from "../modules/execution.mjs";
import { fullFlowModule } from "../modules/fullFlow.mjs";
import { medicalRecordArchiveModule } from "../modules/medicalRecordArchive.mjs";
import { patientModule } from "../modules/patient.mjs";
import { pharmacyModule } from "../modules/pharmacy.mjs";

export const modules = {
  pharmacy: pharmacyModule,
  billing: billingModule,
  admin: adminModule,
  patient: patientModule,
  doctor: doctorModule,
  execution: executionModule,
  fullFlow: fullFlowModule,
  "full-flow": fullFlowModule,
  medicalRecordArchive: medicalRecordArchiveModule,
  "medical-record-archive": medicalRecordArchiveModule,
  antiFakeSuccess: antiFakeSuccessModule,
  "anti-fake-success": antiFakeSuccessModule
};

export function listModules() {
  return Object.entries(modules)
    .filter(([name]) => !["anti-fake-success", "full-flow", "medical-record-archive"].includes(name))
    .map(([name, module]) => ({
      name,
      label: module.label,
      capabilities: module.capabilities?.length || 0,
      skipBuild: Boolean(module.skipBuild)
    }));
}

export function getModule(name) {
  const module = modules[name];
  if (!module) {
    throw new Error(`Unknown module '${name}'. Available modules: ${Object.keys(modules).join(", ")}`);
  }
  return module;
}
