# AISuper React Client

React + TypeScript client for the headless server in `../kotlin/server`.

## Features

- Health check against `GET /health`
- Session create/list/state APIs
- Action/value/module-command forms
- Live state updates via SSE (`/sessions/{id}/events`)
- PWA manifest + service worker for app-shell caching

## Quick start (Windows PowerShell)

```powershell
Set-Location "D:\Work\Mobile\Android\AISuper\client-react"
npm install
npm run dev
```

The client defaults to `http://localhost:8080` and can be changed in the UI.

## Build

```powershell
Set-Location "D:\Work\Mobile\Android\AISuper\client-react"
npm run build
npm run preview
```

The TinyJS desktop app ships a build of this client. After a change here or in `packages/applet-web-runtime`, run `npm run build:tinyjs` and commit the result. `node check.mjs` fails when it is out of date.

## Run server (separate terminal)

```powershell
Set-Location "D:\Work\Mobile\Android\AISuper\kotlin"
.\gradlew.bat :server:run
```

