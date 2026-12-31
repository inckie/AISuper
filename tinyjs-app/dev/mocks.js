/**
 * Mock rules for `tinyjs dev`, from `dev/mocks.json`: an array of rules, read again when the file changes.
 *
 * @wk-id tinyjs/dev-mocks
 * @wk-title TinyJS Mock Rules in Development (dev/mocks.js)
 * @wk-tags tinyjs, mocks, testing
 * @wk-categories ai-harness-skill
 *
 * `tinyjs build` packs only `src/backend`, so a built app has neither this file nor `MockRegistry`.
 */
import { MockRegistry } from './mocking.js';

export const mocks = new MockRegistry();

const dir = decodeURIComponent(new URL('.', import.meta.url).pathname).replace(/^\/([A-Za-z]:)/, '$1');

/** A file that is not there means no rules. One with an error in it changes nothing. */
export async function readRules() {
  const bytes = await tjs.readFile(`${dir}mocks.json`).catch(() => null);
  try {
    const rules = bytes ? JSON.parse(new TextDecoder().decode(bytes)) : [];
    if (!Array.isArray(rules) || rules.some((it) => typeof it?.target !== 'string')) throw new Error('needs an array of rules with a target');
    mocks.clear();
    for (const rule of rules) mocks.inject(rule);
    if (rules.length) console.log(`[Mocks] ${rules.length} rules from dev/mocks.json`);
  } catch (err) {
    console.error('[Mocks] dev/mocks.json:', err.message);
  }
}

/** The folder and not the file, because an editor can replace the file. */
export async function watchRules() {
  await readRules();
  tjs.watch(dir, (name) => {
    if (!name || name === 'mocks.json') void readRules();
  });
}
