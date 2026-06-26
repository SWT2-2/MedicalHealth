import { readProjectFile } from "./projectFiles.mjs";
import { makeFinding } from "./report.mjs";

export function buildConnectionMatrix({ moduleConfig, routes, apis, storeActions, pageControls }) {
  const requirements = readProjectFile(moduleConfig.requirements || "docs/1_requirements.md").text;
  const rows = [];
  const findings = [];

  for (const capability of moduleConfig.capabilities || []) {
    const requirementEvidence = findRequirementEvidence(requirements, capability.requirementKeywords || capability.keywords || []);
    const backend = findRoutes(routes, capability);
    const frontend = findApis(apis, capability);
    const store = findStoreActions(storeActions, capability);
    const page = findPageControls(pageControls, capability);
    const status = resolveStatus({ capability, backend, frontend, store, page });
    const notes = notesFor({ backend, frontend, store, page, capability });

    rows.push({
      capability: capability.name,
      requirementEvidence: requirementEvidence || "not found in scanned docs",
      backendEndpoint: backend.map(formatRoute).join("<br>") || "backend missing / needs decision",
      frontendApi: frontend.map((item) => `${item.client}.${item.methodName} ${item.httpMethod} ${item.path}`).join("<br>") || "missing",
      storeAction: store.map((item) => `${item.actionName} -> ${item.call} (${item.filePath}:${item.line})`).join("<br>") || "missing",
      pageControl: page.map((item) => `${item.kind}: ${item.detail} (${item.filePath}:${item.line})`).slice(0, 4).join("<br>") || "missing",
      status,
      notes
    });

    if (status.startsWith("P0") || status.startsWith("P1")) {
      findings.push(makeFinding({
        severity: capability.severity || "P0",
        area: "connection",
        name: `${capability.name} has backend evidence but incomplete frontend chain`,
        evidence: notes,
        suggestion: "Add the missing API, store/action, or page control layer before treating this capability as connected."
      }));
    } else if (!backend.length) {
      findings.push(makeFinding({
        severity: "Info",
        area: "backend",
        name: `${capability.name} backend evidence not found`,
        evidence: "backend missing / needs decision",
        suggestion: "Do not fake this in the frontend; confirm requirements and backend implementation first."
      }));
    }
  }

  return {
    module: moduleConfig.name,
    generatedFrom: {
      backendRoutes: routes.length,
      frontendApis: apis.length,
      storeActions: storeActions.length,
      pageControls: pageControls.length
    },
    rows,
    findings
  };
}

function resolveStatus({ capability, backend, frontend, store, page }) {
  if (!backend.length) return "backend missing / needs decision";
  const missing = [];
  if (!frontend.length) missing.push("frontend API");
  if (!store.length && !capability.allowPageDirectApi) missing.push("store/action");
  if (!page.length) missing.push("page control");
  if (!missing.length) return "connected";
  return `${capability.severity || "P0"} missing ${missing.join(", ")}`;
}

function notesFor({ backend, frontend, store, page, capability }) {
  const pieces = [];
  if (backend.length) pieces.push(`${backend.length} backend route(s)`);
  if (frontend.length) pieces.push(`${frontend.length} API method(s)`);
  if (store.length) pieces.push(`${store.length} store/action call(s)`);
  if (page.length) pieces.push(`${page.length} page evidence item(s)`);
  if (capability.needsDecision) pieces.push("needs-decision, do not hard-code product outcome");
  return pieces.join("; ") || "no static evidence found";
}

function findRequirementEvidence(text, keywords) {
  for (const keyword of keywords) {
    const index = text.indexOf(keyword);
    if (index >= 0) {
      const start = Math.max(0, text.lastIndexOf("\n", index - 80));
      const end = text.indexOf("\n", index + 80);
      return text.slice(start, end > 0 ? end : index + 80).trim();
    }
  }
  return "";
}

function findRoutes(routes, capability) {
  return routes.filter((route) => matchAny(`${route.method} ${route.path} ${route.controllerFile} ${route.handler}`, capability.backend || capability.keywords || []));
}

function findApis(apis, capability) {
  return apis.filter((api) => matchAny(`${api.client}.${api.methodName} ${api.httpMethod} ${api.path}`, capability.frontendApi || capability.keywords || []));
}

function findStoreActions(actions, capability) {
  return actions.filter((action) => matchAny(`${action.actionName} ${action.call} ${action.filePath}`, capability.store || capability.frontendApi || capability.keywords || []));
}

function findPageControls(controls, capability) {
  return controls.filter((control) => matchAny(`${control.detail} ${control.filePath} ${control.apiCalls.join(" ")} ${control.actionCalls.join(" ")}`, capability.page || capability.frontendApi || capability.keywords || []));
}

function matchAny(haystack, needles) {
  const lower = haystack.toLowerCase();
  return needles.some((needle) => lower.includes(String(needle).toLowerCase()));
}

function formatRoute(route) {
  return `${route.method} ${route.path} (${route.controllerFile}:${route.line})`;
}
