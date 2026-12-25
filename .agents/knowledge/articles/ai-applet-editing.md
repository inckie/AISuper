---
categories:
- system-overview
created: '2026-12-25T02:30:00.000000+00:00'
id: ai-applet-editing
modified: '2026-12-25T02:30:00.000000+00:00'
tags:
- ai
- android
- editing
- settings
title: Editing Applets with AI on Android
type: leaf
---

# Editing Applets with AI on Android

The Android app can edit and create applets by itself, without a PC: the user chats with an AI model, and the running applet changes as it works. Tools, prompt and safety rules for the agent are in [[ai-harness-skill|AI Harness Skill]].

## Setting up a model

**Settings** (from the applet list or the chat) holds everything that is not about one applet: the applets folder, the MCP server switch, and the AI providers.

- Any OpenAI-compatible API works. Google Gemini (`https://generativelanguage.googleapis.com/v1beta/openai`) is there by default; **+ Add provider** adds others.
- Each provider has a name, base URL, API key and model. **Load models** fetches the list from the provider. The selected provider is the one the chat uses.
- API keys are encrypted with a key from the Android Keystore ([[src:internals/ai-settings-store]]).
- The applet's files and logs are sent to the provider. Free tiers may use them for training, and limit the requests per day; the Flash-Lite models usually allow the most.

## Opening the chat

- **AI** in the status bar of a running applet, or **⋮ > Edit with AI** in the applet list, edits an existing applet.
- **+ New** in the applet list creates a starter folder applet with a default style and opens the chat for it.

### Side by side

| Window | Layout |
|---|---|
| Phone, or a folded foldable | The chat covers the applet |
| Tablet, or any window with a smallest width of 600 dp or more | Applet on the left, chat on the right (40% of the width, 320 to 480 dp) |
| Unfolded foldable, vertical fold | Applet and chat meet at the fold |
| Half open, horizontal fold | Applet on the top half, chat on the bottom half |

Folding, unfolding and rotating keep the applet's state, the chat and unsaved changes. The pane positions come from `splitPanes` ([[src:internals/side-pane-layout]]); `MainActivity` supplies the folds from `androidx.window`.

## Staging and saving

The AI never writes straight to an existing applet. Its edits go to an in-memory copy ([[src:internals/overlay-fs]]), and the applet runs from that copy.

| Applet | Saving |
|---|---|
| New folder applet | The AI commits by itself after a clean reload; the user can also press **Commit** |
| Existing folder applet | The user presses **Commit** |
| Zip applet | The app asks to repack when the AI is done; **Repack zip** in the chat does the same later |

- **Discard** drops all unsaved changes and reloads the saved version.
- Leaving an applet with unsaved changes asks to save, discard or cancel. Unsaved changes are lost if Android ends the app.
- Before a zip is replaced, the old one is stored in app storage. The last 10 backups per applet are kept, and **⋮ > Restore backup** brings back the newest one.

## Pack and unpack

**⋮ > Pack to zip** and **⋮ > Unpack to folder** convert an applet in the applets folder ([[src:internals/applet-packaging]]). Close the applet first if it is running. Unpacking keeps a backup of the zip.
