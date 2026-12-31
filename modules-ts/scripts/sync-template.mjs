import { promises as fs } from "node:fs";
import { stripTypeScriptTypes } from "node:module";
import path from "node:path";
import { fileURLToPath } from "node:url";

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const modulesTsRoot = path.resolve(__dirname, "..");
const repoRoot = path.resolve(modulesTsRoot, "..");
const templateRoot = path.join(repoRoot, "template");

/** TinyJS runs the sources as they are, so it gets JavaScript. Without the first comment, which is a wiki page. */
const toJavaScript = (source, name) =>
  `// A copy of packages/${name}. Do not edit: run \`npm run sync-template\` in modules-ts.\n` +
  stripTypeScriptTypes(source).replace(/^\/\*\*[\s\S]*?\*\/\s*/, "").replace(/ from '(\.\/\w+)'/g, " from '$1.js'")
    .replace(/[ \t]+$/gm, "").replace(/\n{3,}/g, "\n\n").trimStart();

const filesToSync = [
  ...["permissions", "nativeModules", "xml", "storageScope", "osModule", "appletScript", "appletCore"].map((name) => ({
    src: path.join(repoRoot, "packages", "rpc-core-ts", "src", `${name}.ts`),
    dest: path.join(repoRoot, "tinyjs-app", "src", "backend", "shared", `${name}.js`),
    convert: (source) => toJavaScript(source, `rpc-core-ts/src/${name}.ts`)
  })),
  {
    src: path.join(repoRoot, "packages", "diagnostics-ts", "src", "mocking.ts"),
    dest: path.join(repoRoot, "tinyjs-app", "dev", "mocking.js"),
    convert: (source) => toJavaScript(source, "diagnostics-ts/src/mocking.ts")
  },
  {
    src: path.join(modulesTsRoot, "types", "runtime-globals.d.ts"),
    dest: path.join(templateRoot, "typescript", "types", "runtime-globals.d.ts")
  },
  {
    src: path.join(modulesTsRoot, "polyfills.ts"),
    dest: path.join(templateRoot, "typescript", "polyfills.ts"),
    convert: (source) => source.replace("../packages/rpc-core-ts/src/xml.ts", "./xml.ts")
  },
  {
    src: path.join(repoRoot, "packages", "rpc-core-ts", "src", "xml.ts"),
    dest: path.join(templateRoot, "typescript", "xml.ts")
  },
  {
    src: path.join(modulesTsRoot, "test-setup.ts"),
    dest: path.join(templateRoot, "typescript", "test-setup.ts")
  },
  {
    src: path.join(modulesTsRoot, "tsconfig.json"),
    dest: path.join(templateRoot, "typescript", "tsconfig.json")
  },
  {
    src: path.join(repoRoot, "packages", "applet-web-runtime", "src", "types.ts"),
    dest: path.join(templateRoot, "applet", "types", "layout-types.ts")
  }
];

// --check writes nothing and fails when a copy is outdated. Line endings are ignored.
const check = process.argv.includes("--check");
const read = async (file) => (await fs.readFile(file, "utf8")).replaceAll("\r\n", "\n");

for (const { src, dest, convert = (it) => it } of filesToSync) {
  const source = convert(await read(src)); // a missing source stops the script with an error
  const name = path.relative(repoRoot, dest);
  if (!check) {
    await fs.mkdir(path.dirname(dest), { recursive: true });
    await fs.writeFile(dest, source);
    console.log(`Synced ${name}`);
  } else if (source !== await read(dest).catch(() => null)) {
    console.error(`${name} is outdated. Run: npm run sync-template (in modules-ts)`);
    process.exitCode = 1;
  }
}
