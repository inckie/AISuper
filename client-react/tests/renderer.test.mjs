import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { after, test } from 'node:test';
import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer } from 'vite';

// Without vite.config.ts: its paths to React's files keep Vite from loading React as a CommonJS package.
const vite = await createServer({
  configFile: false,
  resolve: { dedupe: ['react'] },
  esbuild: { jsx: 'automatic' },
  server: { middlewareMode: true, hmr: false, ws: false },
  appType: 'custom',
  logLevel: 'error'
});
after(() => vite.close());
const { PermissionsPanel, WidgetRenderer } = await vite.ssrLoadModule('../packages/applet-web-runtime/src/index.ts');

const props = (widget, rest) => ({ widget, values: {}, onValueChange() {}, onAction() {}, ...rest });
const draw = (widget, rest) => renderToStaticMarkup(createElement(WidgetRenderer, props(widget, rest)));

/** The element with this tag in what the renderer returns, with its event handlers. */
function find(node, tag) {
  if (Array.isArray(node)) return node.map((child) => find(child, tag)).find(Boolean);
  if (!node?.props) return undefined;
  return node.type === tag ? node : find(node.props.children, tag);
}

function sent(widget, tag, target) {
  const values = [];
  const content = WidgetRenderer(props({ id: 'x', ...widget }, { onValueChange: (_, value) => values.push(value) })).props.children;
  find(content.type(content.props), tag).props.onChange({ target });
  return values;
}

test('text is sent as typed', () => {
  for (const typed of ['1.0', 'true', '12345678901234567890', ' a ', '', '[1]']) {
    assert.deepEqual(sent({ type: 'TextField' }, 'input', { value: typed }), [typed]);
  }
  assert.deepEqual(sent({ type: 'Dropdown', options: [{ value: '10', label: 'Ten' }] }, 'select', { value: '10' }), ['10']);
});

test('switches send booleans and sliders numbers', () => {
  assert.deepEqual(sent({ type: 'Switch' }, 'input', { checked: true }), [true]);
  assert.deepEqual(sent({ type: 'Slider' }, 'input', { value: '2.5' }), [2.5]);
});

test('a style sheet may leave out any part', () => {
  const widget = { type: 'Button', text: 'Go', classes: ['wide'] };
  for (const styleSheet of [{}, { tokens: {} }, { defaults: {} }, { classes: {} }, { tokens: { values: {} }, defaults: {} }]) {
    assert.match(draw(widget, { styleSheet }), /Go/);
  }
});

test('slider colours are read as #AARRGGBB', () => {
  const slider = (Slider) => draw({ type: 'Slider', value: 1 }, { styleSheet: { defaults: { Slider } } });
  const drawn = slider({ containerColor: '#80112233', textColor: '#80445566' });
  assert.match(drawn, /accent-color:rgba\(17, 34, 51, 0\.502\)/);
  assert.match(drawn, /color:rgba\(68, 85, 102, 0\.502\)/);
  assert.doesNotMatch(slider({ containerColor: 'nonsense', textColor: 'nonsense' }), /nonsense/);
});

test('the recorded message of the Kotlin server is drawn', () => {
  const file = new URL('../../packages/applet-web-runtime/tests/session-message.json', import.meta.url);
  const message = JSON.parse(readFileSync(file, 'utf8'));
  const drawn = draw(message.layout.layout, { values: message.values, styleSheet: message.styleSheet });
  assert.match(drawn, /Delete/);
  assert.match(drawn, /type="range"/);
  assert.equal(message.modal.title, 'Delete?');
});

test('the permission panel names the applets and their choices', () => {
  const applets = [{ id: 'w', name: 'Weather', modules: [], permissions: [
    { id: 'location', label: 'use your location', sensitivity: 'sensitive', grant: 'deny', methods: ['geo.geoGetCurrent'] }
  ] }];
  const drawn = renderToStaticMarkup(createElement(PermissionsPanel, { applets, onChange() {} }));
  assert.match(drawn, /Weather/);
  assert.match(drawn, /use your location: Don&#x27;t allow/);
  assert.match(renderToStaticMarkup(createElement(PermissionsPanel, { applets: [], onChange() {} })), /No applet has run yet/);
});
