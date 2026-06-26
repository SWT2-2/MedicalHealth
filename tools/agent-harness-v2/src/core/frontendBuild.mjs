import { runFrontendBuild } from "./checkRunner.mjs";

export function maybeRunFrontendBuild({ skipBuild }) {
  if (skipBuild) return { skipped: true, ok: true, message: "frontend build skipped by --skip-build" };
  const result = runFrontendBuild();
  return {
    skipped: false,
    ok: result.status === 0,
    status: result.status,
    stdout: result.stdout,
    stderr: result.stderr,
    message: result.status === 0 ? "frontend build passed" : "frontend build failed"
  };
}
