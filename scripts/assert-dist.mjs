#!/usr/bin/env node
import fs from "node:fs";
import path from "node:path";

const distDir = path.resolve("frontend/dist");
const assetsDir = path.join(distDir, "assets");
const indexHtmlPath = path.join(distDir, "index.html");

function fail(msg) {
  console.error(`[assert-dist] FAIL: ${msg}`);
  process.exit(1);
}

if (!fs.existsSync(indexHtmlPath) || !fs.existsSync(assetsDir)) {
  fail("frontend/dist is missing; run `npm --prefix frontend run build` first.");
}

const files = fs.readdirSync(assetsDir);
const indexHtml = fs.readFileSync(indexHtmlPath, "utf8");
const vendorVueFile = files.find((f) => /^vendor-vue-.*\.js$/.test(f));
const vendorThreeFile = files.find((f) => /^vendor-three-.*\.js$/.test(f));
const patientPortalFile = files.find((f) => /^PatientPortal-.*\.js$/.test(f));

if (!vendorVueFile) fail("vendor-vue-*.js chunk not found.");
if (!vendorThreeFile) fail("vendor-three-*.js chunk not found.");
if (!patientPortalFile) fail("PatientPortal-*.js chunk not found.");

const vendorVueSrc = fs.readFileSync(path.join(assetsDir, vendorVueFile), "utf8");
if (!/(createVNode|createApp|createRenderer|patchProp)/.test(vendorVueSrc) || vendorVueSrc.length < 80_000) {
  fail(`${vendorVueFile} (${vendorVueSrc.length} B) does not appear to contain @vue/runtime-*.`);
}

if (indexHtml.includes("vendor-three") || indexHtml.includes(vendorThreeFile)) {
  fail(`dist/index.html eagerly references ${vendorThreeFile} (modulepreload or script).`);
}

const patientPortalSrc = fs.readFileSync(path.join(assetsDir, patientPortalFile), "utf8");
const staticImportPattern = /\bimport\s*(?:[^"'`]+?\s+from\s*)?["']([^"']+)["']/g;
const staticImports = [];
for (const match of patientPortalSrc.matchAll(staticImportPattern)) {
  staticImports.push(match[1]);
}
const eagerThreeImport = staticImports.find((spec) => spec.includes("vendor-three") || spec.includes(vendorThreeFile));
if (eagerThreeImport) {
  fail(`${patientPortalFile} statically imports Three.js chunk: ${eagerThreeImport}`);
}

console.log(
  `[assert-dist] PASS: ${vendorVueFile} (${(vendorVueSrc.length / 1024).toFixed(1)} kB, contains Vue runtime); ` +
    `${patientPortalFile} has 0 static imports of ${vendorThreeFile}; index.html has 0 vendor-three preload.`
);
