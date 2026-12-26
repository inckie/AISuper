// Runs every check and names the parts that failed. Usage: node check.mjs
import { spawn } from "node:child_process";
import { existsSync } from "node:fs";

const gradlew = process.platform === "win32" ? ".\\gradlew.bat" : "./gradlew";
const jvmTests = [":shared", ":composeApp", ":applet-provider", ":rpc-core"].map((m) => `${m}:jvmTest`).join(" ") + " :server:test :composeApp:testAndroidHostTest";
const installed = (dir) => (existsSync(`${dir}/node_modules`) ? "" : "npm ci && ");

const checks = [
  ["JVM tests", "kotlin", `${gradlew} ${jvmTests} --continue --console=plain`],
  ["JS modules: types and tests", "modules-ts", `${installed("modules-ts")}npm run typecheck && npm test`],
  ["Web client: types and tests", "client-react", `${installed("client-react")}npm run typecheck && npm test && npm run build:tinyjs -- --check`],
  ["TinyJS storage", "tinyjs-app", "node --test tests/*.test.mjs"],
  ["Template copies are current", "modules-ts", "node scripts/sync-template.mjs --check"],
];

const run = ([name, dir, command]) =>
  new Promise((resolve) => {
    const child = spawn(command, { cwd: new URL(`${dir}/`, import.meta.url), shell: true });
    let output = "";
    child.stdout.on("data", (chunk) => (output += chunk));
    child.stderr.on("data", (chunk) => (output += chunk));
    child.on("error", (error) => (output += error));
    child.on("close", (code) => {
      if (code !== 0) console.log(`\n--- ${name} (in ${dir}: ${command})\n${output}`);
      console.log(`${code === 0 ? "PASS" : "FAIL"}  ${name}`);
      resolve(code === 0 ? null : name);
    });
  });

const failed = (await Promise.all(checks.map(run))).filter(Boolean);
console.log(failed.length ? `\nFailed: ${failed.join(", ")}` : "\nAll checks passed.");
process.exitCode = failed.length ? 1 : 0;
