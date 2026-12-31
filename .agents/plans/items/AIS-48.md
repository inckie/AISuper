---
id: AIS-48
kind: feature
position: 6
title: Require a token for the headless server
status: open
priority: minor
acceptance: |-
  - An applet with the module `http` cannot use the server. A test shows it, like `McpAccessTest` for the MCP server.
  - `client-react` works with the token.
created_at: '2026-12-31T22:00:00+00:00'
created_by: claude-code
---

The server on port 8080 (`ServerMain.kt`) answers everyone who reaches it: applets on the same computer, the network, and every website that is open in a browser, because it allows all origins. A test applet gave itself the permission for the location through `POST /permissions`, without a question to the user. The code lets it answer dialogs and run actions of other applets too. The desktop app reads the same saved permissions, so the change stays. This breaks principles 1 and 3 of [[project-laws]].

It is exposed only while somebody runs `:server:run`. The project's owner decided on 31 December 2026 not to fix it now, because headless applets are little used. Until then, run the server only with applets and on networks that you trust.

The MCP server got a token in https://github.com/inckie/AISuper/pull/25. The same check fits here: `McpServer.kt` has it. `client-react` then needs a field for the token, and its `EventSource` can send it only in the URL.
