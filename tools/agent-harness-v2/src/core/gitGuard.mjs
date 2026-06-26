import { basename } from "node:path";
import { spawnSync } from "node:child_process";
import { ROOT } from "./projectFiles.mjs";

function runGit(args) {
  const result = spawnSync("git", args, { cwd: ROOT, encoding: "utf8" });
  if (result.status !== 0) {
    throw new Error(`git ${args.join(" ")} failed: ${result.stderr.trim() || result.stdout.trim()}`);
  }
  return result.stdout.trim();
}

export function guard({ task, mode = "single" }) {
  if (!task) throw new Error("--task is required for guard");
  if (!["single", "parallel"].includes(mode)) throw new Error("--mode must be single or parallel");

  const branch = runGit(["branch", "--show-current"]);
  const root = runGit(["rev-parse", "--show-toplevel"]);
  const status = runGit(["status", "--short"]);
  const expectedBranch = task.startsWith("meilingluo/") ? task : `meilingluo/${task}`;
  const failures = [];
  const warnings = [];

  if (!branch) failures.push("detached HEAD is not allowed for MedicalHealth workflow tasks");
  if (branch === "main" || branch === "meilingluo-fix") {
    failures.push(`current branch '${branch}' is protected; create a feature branch first`);
  }
  if (branch && !branch.startsWith("meilingluo/")) {
    failures.push(`current branch '${branch}' does not match meilingluo/<task>`);
  }
  if (branch && branch !== expectedBranch) {
    warnings.push(`expected branch '${expectedBranch}', current branch is '${branch}'`);
  }
  if (mode === "parallel" && basename(root).toLowerCase() === "swt2-2-medicalhealth") {
    failures.push("parallel mode requires a separate git worktree; do not develop in the main SWT2-2-MedicalHealth directory");
  }
  if (status) warnings.push("working tree is not clean; make sure existing changes belong to this task");

  return {
    title: "Workflow guard",
    mode,
    task,
    root,
    branch: branch || "(detached)",
    expectedBranch,
    status: status ? "dirty" : "clean",
    warnings,
    failures
  };
}
