import { adminModule } from "../modules/admin.mjs";
import { antiFakeSuccessModule } from "../modules/antiFakeSuccess.mjs";
import { billingModule } from "../modules/billing.mjs";
import { pharmacyModule } from "../modules/pharmacy.mjs";

export const modules = {
  pharmacy: pharmacyModule,
  billing: billingModule,
  admin: adminModule,
  antiFakeSuccess: antiFakeSuccessModule,
  "anti-fake-success": antiFakeSuccessModule
};

export function listModules() {
  return Object.entries(modules)
    .filter(([name]) => name !== "anti-fake-success")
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
