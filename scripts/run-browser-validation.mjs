import { execFileSync, spawnSync } from "node:child_process";
import { existsSync, mkdirSync, writeFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const projectName = process.env.FRAMESYNC_COMPOSE_PROJECT;
const repositoryRoot = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const frontendDirectory = resolve(repositoryRoot, "frontend");
const playwrightCli = resolve(frontendDirectory, "node_modules", "@playwright", "test", "cli.js");

if (!/^framesync-fs001-p07-[a-z0-9][a-z0-9_-]*$/.test(projectName ?? "")) {
  throw new Error("Set FRAMESYNC_COMPOSE_PROJECT to the isolated project name used for this run.");
}
if (!existsSync(playwrightCli)) {
  throw new Error("Playwright is not installed. Run pnpm install --frozen-lockfile in frontend first.");
}

const result = spawnSync(process.execPath, [playwrightCli, "test"], {
  cwd: frontendDirectory,
  env: process.env,
  stdio: "inherit",
});
const exitCode = result.status ?? 1;
process.stdout.write(`Playwright exit code: ${exitCode}\n`);
process.stdout.write("HTML report: frontend/playwright-report/index.html\n");

if (exitCode !== 0) {
  try {
    const logs = execFileSync(
      "docker",
      ["compose", "-p", projectName, "logs", "--no-color", "--timestamps", "--tail", "500"],
      { cwd: repositoryRoot, encoding: "utf8", timeout: 15_000, stdio: ["ignore", "pipe", "pipe"] },
    );
    const toolsDirectory = resolve(repositoryRoot, ".tools");
    mkdirSync(toolsDirectory, { recursive: true });
    const logPath = resolve(toolsDirectory, `browser-validation-${projectName}-${Date.now()}.log`);
    writeFileSync(logPath, logs, { encoding: "utf8", flag: "wx" });
    process.stderr.write(`Compose logs saved to ${logPath}\n`);
  } catch (error) {
    process.stderr.write(`Could not collect Compose logs: ${error instanceof Error ? error.message : String(error)}\n`);
  }
}

process.exitCode = exitCode;
