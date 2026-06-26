#!/usr/bin/env node
import { guard } from "./core/gitGuard.mjs";
import { runTextChecks } from "./core/checkRunner.mjs";
import { maybeRunFrontendBuild } from "./core/frontendBuild.mjs";
import { extractSpringRoutes } from "./core/springRouteExtractor.mjs";
import { extractFrontendApis } from "./core/frontendApiExtractor.mjs";
import { extractStoreActions, extractVueControls, extractControlsFromVue } from "./core/vueActionExtractor.mjs";
import { buildConnectionMatrix } from "./core/connectionMatrix.mjs";
import { renderConnectionMatrixMarkdown, renderFindingsMarkdown, renderJson } from "./core/report.mjs";
import { readProjectFile } from "./core/projectFiles.mjs";
import { getModule, listModules } from "./presets/roleWorkflow.mjs";
import { scanAntiFakeSuccess } from "./modules/antiFakeSuccess.mjs";

function usage(exitCode = 0) {
  console.log(`MedicalHealth agent harness v2

Usage:
  node tools/agent-harness-v2/src/cli.mjs list
  node tools/agent-harness-v2/src/cli.mjs guard --task <task-name> --mode single|parallel
  node tools/agent-harness-v2/src/cli.mjs audit --module <module> --format markdown|json
  node tools/agent-harness-v2/src/cli.mjs verify --module <module> --skip-build --fail-on-warn
  node tools/agent-harness-v2/src/cli.mjs connection-audit --module <module> --format markdown|json
  node tools/agent-harness-v2/src/cli.mjs anti-fake --scope frontend|module --module <module optional> --format markdown|json
`);
  process.exit(exitCode);
}

function parseArgs(argv) {
  const args = {
    command: argv[2],
    format: "markdown",
    mode: "single",
    scope: "frontend",
    skipBuild: false,
    failOnWarn: false
  };
  for (let index = 3; index < argv.length; index += 1) {
    const arg = argv[index];
    if (arg === "--module") args.module = argv[++index];
    else if (arg === "--task") args.task = argv[++index];
    else if (arg === "--mode") args.mode = argv[++index];
    else if (arg === "--format") args.format = argv[++index];
    else if (arg === "--scope") args.scope = argv[++index];
    else if (arg === "--skip-build") args.skipBuild = true;
    else if (arg === "--fail-on-warn") args.failOnWarn = true;
    else if (arg === "--help" || arg === "-h") usage(0);
    else throw new Error(`Unknown argument: ${arg}`);
  }
  return args;
}

function print(payload, format, markdownRenderer) {
  if (format === "json") console.log(renderJson(payload));
  else if (format === "markdown") console.log(markdownRenderer(payload));
  else throw new Error("--format must be markdown or json");
}

function makeExtractionContext(moduleConfig) {
  const routes = extractSpringRoutes({ files: moduleConfig.routeFiles || [] });
  const apis = extractFrontendApis(moduleConfig.files?.api || "frontend/src/api/services.ts");
  const storeActions = extractStoreActions(["frontend/src/stores"]);
  const pageControls = moduleConfig.files?.page
    ? exactPageControls(moduleConfig.files.page)
    : extractVueControls(moduleConfig.pageDirs || ["frontend/src/components/workspaces", "frontend/src/views"]);
  return { routes, apis, storeActions, pageControls };
}

function exactPageControls(files) {
  return asArray(files).flatMap((file) => {
    const source = readProjectFile(file);
    return source.exists ? extractControlsFromVue(file, source.text) : [];
  });
}

function asArray(value) {
  if (!value) return [];
  return Array.isArray(value) ? value : [value];
}

function runConnectionAudit(moduleName) {
  if (!moduleName) throw new Error("--module is required for connection-audit");
  const moduleConfig = getModule(moduleName);
  const context = makeExtractionContext(moduleConfig);
  return buildConnectionMatrix({ moduleConfig, ...context });
}

function runAudit(moduleName) {
  if (!moduleName) throw new Error("--module is required for audit");
  const moduleConfig = getModule(moduleName);
  if (moduleConfig.name === "antiFakeSuccess") return scanAntiFakeSuccess({ scope: "frontend" });
  const matrix = runConnectionAudit(moduleName);
  const textFindings = runTextChecks(moduleConfig);
  const antiFakeFindings = scanAntiFakeSuccess({ scope: "module", moduleConfig });
  return [...matrix.findings, ...textFindings, ...antiFakeFindings];
}

function hasBlockingFindings(findings, failOnWarn) {
  return findings.some((finding) => finding.status === "fail")
    || (failOnWarn && findings.some((finding) => finding.status === "warn"));
}

async function main() {
  const args = parseArgs(process.argv);
  if (!args.command || args.command === "help") usage(0);

  if (args.command === "list") {
    console.log("# Available v2 modules\n");
    for (const item of listModules()) {
      console.log(`- ${item.name}: ${item.label} (${item.capabilities} capabilities${item.skipBuild ? ", skip build" : ""})`);
    }
    return 0;
  }

  if (args.command === "guard") {
    const result = guard({ task: args.task, mode: args.mode });
    console.log(`# ${result.title}\n`);
    console.log(`- Mode: ${result.mode}`);
    console.log(`- Task: ${result.task}`);
    console.log(`- Root: \`${result.root}\``);
    console.log(`- Branch: \`${result.branch}\``);
    console.log(`- Expected branch: \`${result.expectedBranch}\``);
    console.log(`- Status: ${result.status}`);
    if (result.warnings.length) {
      console.log("\nWarnings:");
      for (const warning of result.warnings) console.log(`- ${warning}`);
    }
    if (result.failures.length) {
      console.error("\nFailures:");
      for (const failure of result.failures) console.error(`- ${failure}`);
      return 1;
    }
    console.log("\nGuard passed.");
    return 0;
  }

  if (args.command === "connection-audit") {
    const matrix = runConnectionAudit(args.module);
    print(matrix, args.format, (payload) => renderConnectionMatrixMarkdown(`Connection audit: ${args.module}`, payload, payload.generatedFrom));
    return 0;
  }

  if (args.command === "anti-fake") {
    const moduleConfig = args.module ? getModule(args.module) : undefined;
    const findings = scanAntiFakeSuccess({ scope: args.scope, moduleConfig });
    print({ scope: args.scope, module: args.module, findings }, args.format, (payload) => renderFindingsMarkdown("Anti-fake success scan", payload.findings, { Scope: payload.scope, Module: payload.module || "(all frontend)" }));
    return 0;
  }

  if (args.command === "audit") {
    const findings = runAudit(args.module);
    print({ module: args.module, findings }, args.format, (payload) => renderFindingsMarkdown(`Module audit: ${args.module}`, payload.findings));
    return 0;
  }

  if (args.command === "verify") {
    const moduleConfig = getModule(args.module);
    const findings = runAudit(args.module);
    print({ module: args.module, findings }, args.format, (payload) => renderFindingsMarkdown(`Module verify: ${args.module}`, payload.findings));
    const build = maybeRunFrontendBuild({ skipBuild: args.skipBuild || moduleConfig.skipBuild });
    console.log(`\nBuild: ${build.message}`);
    if (!build.ok) {
      if (build.stdout) console.log(build.stdout);
      if (build.stderr) console.error(build.stderr);
      return 1;
    }
    return hasBlockingFindings(findings, args.failOnWarn) ? 1 : 0;
  }

  throw new Error(`Unknown command: ${args.command}`);
}

main()
  .then((code) => process.exit(code))
  .catch((error) => {
    console.error(error.message);
    process.exit(1);
  });
