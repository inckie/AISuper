# AISuper rules for agents

## Read first

The project laws: `.agents/knowledge/categories/project-laws.md`. They come before everything else here. If a task can only be done by breaking one, stop and report it.

## Before you finish

Run `node check.mjs` from the root. It runs the JVM tests, the JavaScript tests, the type checks and the template drift check, and names what failed. It needs:

- Node.js 24
- Java: on Windows, set `JAVA_HOME` to `C:\Program Files\Android\Android Studio\jbr`
- the Android SDK: `sdk.dir` in `kotlin/local.properties`, or `ANDROID_HOME`

It does not cover the Android app build or `cui-app`, and covers only the storage and the page of `tinyjs-app`. For Android code, also run `gradlew :androidApp:assembleDebug` in `kotlin`. The C++ smoke test is in `cui-app/README.md`.

## Where things are

| Folder | Content |
| :--- | :--- |
| `kotlin/shared` | Core: applets, JS engines, native modules, MCP server. No Compose UI. |
| `kotlin/composeApp`, `kotlin/androidApp` | Compose UI, Android widgets, the Android app |
| `kotlin/server`, `client-react` | Headless server and its web client |
| `kotlin/native-bridge`, `cui-app` | C++ desktop client |
| `tinyjs-app` | Runtime written in JavaScript, without Kotlin |
| `packages` | Code shared between these, and with FluentOS |
| `modules-ts` | TypeScript modules for applets |
| `template`, `.agents/sample-applets` | Starting point and examples for applet authors |
| `.agents/knowledge` | The wiki. Start at `categories/system-overview.md`. |

## Rules

- Write the shortest change that works, and fix causes instead of symptoms: `.agents/knowledge/articles/ponytail-skill.md`.
- Leave one runnable check for logic that can break. It must load the real code, not a copy of it.
- Several files in `template` are copies. Edit the source, then run `npm run sync-template` in `modules-ts`.
- The page of `tinyjs-app` is a build of `client-react`. After a change there or in `packages/applet-web-runtime`, run `npm run build:tinyjs` in `client-react`.
- Update the wiki when a change makes it wrong. Use the WikiKnowledge tools, and never edit text between `human:start` and `human:end`.
- To build or debug an applet, start with `.agents/knowledge/articles/applet-developer-skill.md`.
