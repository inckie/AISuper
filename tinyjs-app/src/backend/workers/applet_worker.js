/**
 * @wk-id tinyjs/applet-worker
 * @wk-title Sandboxed Applet Worker Isolate (applet_worker.js)
 * @wk-tags tinyjs, worker, feature, js-module, sandbox, isolate
 * @wk-categories tinyjs-runtime
 *
 * # Applet Worker Isolate
 *
 * Runs one feature script or one JS module in an isolate of its own. The functions that applets call come from the
 * shared `appletScript.js`.
 *
 * The session gives a feature script a `SharedArrayBuffer`. Its calls then wait for the answer, see
 * `sync_rpc.js`. Calls of a module answer a Promise, because a module answers several calls at once.
 */
import { createAppletScript } from '../shared/appletScript.js';
import { SyncRpcClient } from '../sync_rpc.js';

const host = { post: (message) => globalThis.postMessage(message) };
const script = createAppletScript(host);

globalThis.onmessage = ({ data }) => {
  if (data?.type === 'init' && data.sab) {
    const client = new SyncRpcClient(data.sab);
    host.callNow = (method, args) => client.call(method, args);
  }
  script.receive(data);
};
