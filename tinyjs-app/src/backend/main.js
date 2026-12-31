/**
 * @wk-id tinyjs/main
 * @wk-title TinyJS Backend Entry Point (main.js)
 * @wk-tags tinyjs, runtime, backend, entrypoint, rpc, cli, drag-drop
 * @wk-categories tinyjs-runtime
 *
 * # TinyJS Backend Entry Point
 *
 * The root process file executed by txiki.js when TinyJS initializes.
 * Exposes the IPC bridge API between the native system WebView frontend and the QuickJS backend.
 *
 * ## Responsibilities
 * 1. **CLI Argument Processing (`init(app)`)**:
 *    Inspects `tjs.args` for folders, manifests (`applet.json`), or `.zip` archives passed on startup.
 * 2. **Native Drag & Drop Handling (`onOpenFiles(paths, app)`)**:
 *    Invoked by TinyJS launcher when folders or archives are dropped directly onto the window.
 * 3. **Frontend RPC API (`export const api`)**:
 *    - `createSession({ manifestPath })`: Resolves manifest and starts a new session.
 *    - `getState({ sessionId })`: Retrieves current snapshot.
 *    - `sendAction({ sessionId, action, args })`: Dispatches button click or UI action to feature isolate.
 *    - `setValue({ sessionId, id, value })`: Updates state value from user input (e.g. TextField, Switch).
 *    - `respondModal({ sessionId, id, confirmed })`: Delivers confirmation decision to pending isolate.
 */
import { AppletSession } from './applet_session.js';
import { resolveAppletManifest } from './applet_resolver.js';
import { savedPermissions } from './permission_file.js';

let appInstance = null;
let currentSession = null;
const sessions = new Map();

/** Mock rules while developing. A built app does not have the file, because only `src/backend` is packed. */
const devMocks = import('../../dev/mocks.js').then(async ({ mocks, watchRules }) => {
  await watchRules();
  return mocks;
}).catch(() => null);

async function loadAppletFromPath(targetPath) {
  console.log(`[Backend] Loading applet from path: ${targetPath}`);
  const manifestPath = await resolveAppletManifest(targetPath);
  console.log(`[Backend] Resolved manifest: ${manifestPath}`);

  // Close previous session if any
  if (currentSession) {
    try {
      sessions.delete(currentSession.sessionId);
      currentSession.close();
    } catch (_) {}
    currentSession = null;
  }

  const sessionId = `sess_${Date.now()}_${Math.random().toString(36).substring(2, 6)}`;
  const session = new AppletSession(sessionId, manifestPath, (snapshot) => {
    if (appInstance) {
      appInstance.push('state', snapshot);
    }
  }, appInstance);

  session.mocks = await devMocks;

  // Before load(): the applet can ask for a permission while it starts, and the answer needs the session.
  currentSession = session;
  sessions.set(sessionId, session);
  try {
    await session.load();
  } catch (err) {
    sessions.delete(sessionId);
    if (currentSession === session) currentSession = null;
    session.close();
    throw err;
  }

  const state = session.getSnapshot('initial');
  if (appInstance) {
    appInstance.push('session_created', {
      id: sessionId,
      manifestPath,
      state
    });
    appInstance.push('state', state);
  }

  return { id: sessionId, manifestPath, state };
}

export const api = {
  async health() {
    return { ok: true, runtime: 'txiki.js', time: new Date().toISOString() };
  },

  async listSessions() {
    return Array.from(sessions.keys());
  },

  async createSession({ manifestPath }) {
    if (!manifestPath || manifestPath.trim() === '') {
      // Empty: return no session, prompting drag-and-drop landing screen
      return { id: '', manifestPath: '', state: null };
    }
    return await loadAppletFromPath(manifestPath);
  },

  async getState({ sessionId }) {
    const session = sessions.get(sessionId) || currentSession;
    if (!session) {
      return null;
    }
    return session.getSnapshot('poll');
  },

  async sendAction({ sessionId, action, args }) {
    const session = sessions.get(sessionId) || currentSession;
    if (!session) {
      throw new Error(`Session '${sessionId}' not found.`);
    }
    await session.sendAction(action, args || []);
    const state = session.getSnapshot(`action:${action}`);
    if (appInstance) {
      appInstance.push('state', state);
    }
    return state;
  },

  async setValue({ sessionId, id, value }) {
    const session = sessions.get(sessionId) || currentSession;
    if (!session) {
      throw new Error(`Session '${sessionId}' not found.`);
    }
    session.setValue(id, value);
    const state = session.getSnapshot(`setValue:${id}`);
    if (appInstance) {
      appInstance.push('state', state);
    }
    return state;
  },

  async moduleCommand({ sessionId, moduleType, target, command, args }) {
    console.log(`[Backend] Module command: ${moduleType}/${target}/${command}`, args);
    const session = sessions.get(sessionId) || currentSession;
    if (!session) {
      throw new Error(`Session '${sessionId}' not found.`);
    }
    return session.getSnapshot('moduleCommand');
  },

  /** The permission screen: every applet that has run, its modules and the user's choices. */
  async getPermissions() {
    return savedPermissions().list();
  },

  async setPermission({ appletId, permission, grant }) {
    await savedPermissions().setGrant(appletId, permission, grant);
    return savedPermissions().list();
  },

  async respondModal({ sessionId, id, confirmed }) {
    const session = sessions.get(sessionId) || currentSession;
    if (!session) {
      throw new Error(`Session '${sessionId}' not found.`);
    }
    session.respondToModal(id, confirmed);
    const state = session.getSnapshot('modal_response');
    if (appInstance) {
      appInstance.push('state', state);
    }
    return state;
  }
};

// Called by TinyJS when files/folders are passed via CLI or dragged & dropped onto window
export async function onOpenFiles(paths, app) {
  console.log('[Backend] onOpenFiles received:', paths);
  if (paths && paths.length > 0) {
    try {
      await loadAppletFromPath(paths[0]);
    } catch (err) {
      console.error('[Backend] Failed to load opened path:', err);
      if (app) {
        app.push('error', { message: err.message });
      }
    }
  }
}

export function init(app) {
  appInstance = app;
  console.log('[Backend] AISuper Pure JS backend initialized.');

  // Check if CLI arguments were passed directly
  if (typeof tjs !== 'undefined' && Array.isArray(tjs.args)) {
    const candidateArgs = tjs.args.slice(1).filter(a => a && !a.startsWith('-') && !a.endsWith('tjs.exe'));
    if (candidateArgs.length > 0) {
      const cliPath = candidateArgs[candidateArgs.length - 1];
      console.log('[Backend] Discovered CLI argument path:', cliPath);
      loadAppletFromPath(cliPath).catch(err => {
        console.error('[Backend] Failed to load CLI argument:', err);
      });
    }
  }
}
