// The page of tinyjs-app is a build of this client. Usage: node scripts/tinyjs-page.mjs [--check]
import { existsSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { build } from "vite";

const page = fileURLToPath(new URL("../../tinyjs-app/src/frontend/", import.meta.url));
const check = process.argv.includes("--check");
const { output } = await build({
  root: fileURLToPath(new URL("..", import.meta.url)),
  logLevel: "warn",
  build: { outDir: page, emptyOutDir: true, write: !check },
});

// Names of assets contain a hash of their content
const missing = output.map((file) => file.fileName).filter((name) => !existsSync(page + name));
if (check && missing.length) {
  console.error(`tinyjs-app/src/frontend is out of date (${missing.join(", ")}). Run: npm run build:tinyjs in client-react`);
  process.exit(1);
}
