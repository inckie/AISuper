import { Worker as NodeWorker } from 'node:worker_threads';

/** Runs the real worker files in threads of Node, which has another interface for them. */
export class WebWorker {
  constructor(url) {
    this.thread = new NodeWorker(
      `const { parentPort } = require('node:worker_threads');
       globalThis.postMessage = (data) => parentPort.postMessage(data);
       const ready = import(${JSON.stringify(url.href)});
       parentPort.on('message', async (data) => { await ready; globalThis.onmessage({ data }); });`,
      { eval: true }
    );
    this.thread.on('message', (data) => this.onmessage({ data }));
  }
  postMessage(data) { this.thread.postMessage(data); }
  terminate() { this.thread.terminate(); }
}
