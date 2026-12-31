/**
 * The function `xmlParse` of applets, for the cores written in JavaScript.
 *
 * @wk-id applet-xml-parse-ts
 * @wk-tags typescript, xml, applet-runtime
 * @wk-categories applet-lifecycle
 *
 * The same rules as `XmlJsonParser.kt` in kotlin/shared; tests/core-cases.json is checked against both.
 * FluentOS imports this file. TinyJS and the applet template have copies, made by `npm run sync-template` in
 * modules-ts, so only types that can be erased are used here. See [[law-core-contracts]].
 */

interface XmlNode {
  name: string;
  attributes: Map<string, string>;
  children: Map<string, XmlNode[]>;
  text: string;
}

const decodeEntities = (value: string) =>
  value.replace(/&amp;/g, '&').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"').replace(/&apos;/g, "'");

function parseAttributes(text: string): Map<string, string> {
  const attributes = new Map<string, string>();
  let rest = text;
  while (rest) {
    const match = /^([^\s=]+)\s*=\s*(?:"([^"]*)"|'([^']*)')\s*/.exec(rest);
    if (!match) {
      if (rest.startsWith('=')) break; // Kotlin stops here too
      throw new Error(`Invalid attribute at '${rest}'`);
    }
    attributes.set(match[1], decodeEntities(match[2] ?? match[3]));
    rest = rest.slice(match[0].length);
  }
  return attributes;
}

function toJson(node: XmlNode): Record<string, unknown> {
  const out: [string, unknown][] = [];
  if (node.attributes.size > 0) out.push(['@attributes', Object.fromEntries(node.attributes)]);
  const text = node.text.trim();
  if (text) out.push(['#text', text]);
  for (const [name, nodes] of node.children) out.push([name, nodes.length === 1 ? toJson(nodes[0]) : nodes.map(toJson)]);
  return Object.fromEntries(out);
}

function parse(input: string): Record<string, unknown> {
  const xml = input.trim();
  const stack: XmlNode[] = [];
  let root: XmlNode | null = null;
  let index = 0;

  /** The text from [start] to the next [mark], which it skips. */
  const readTo = (mark: string, start: number): string => {
    const end = xml.indexOf(mark, start);
    if (end < 0) throw new Error(`No '${mark}' after position ${index}`);
    index = end + mark.length;
    return xml.slice(start, end);
  };

  while (index < xml.length) {
    const parent: XmlNode | undefined = stack[stack.length - 1];
    if (xml[index] !== '<') {
      const next = xml.indexOf('<', index);
      const chunk = xml.slice(index, next < 0 ? xml.length : next);
      if (parent && chunk.trim()) parent.text += decodeEntities(chunk);
      index += chunk.length;
    } else if (xml.startsWith('<!--', index)) {
      readTo('-->', index + 4);
    } else if (xml.startsWith('<![CDATA[', index)) {
      const text = readTo(']]>', index + 9);
      if (parent) parent.text += text;
    } else if (xml.startsWith('<?', index)) {
      readTo('?>', index + 2);
    } else if (xml.startsWith('</', index)) {
      const name = readTo('>', index + 2).trim();
      if (stack.pop()?.name !== name) throw new Error(`Unexpected closing tag </${name}>`);
    } else {
      let inner = readTo('>', index + 1).trim();
      const selfClosing = inner.endsWith('/');
      if (selfClosing) inner = inner.slice(0, -1).trim();
      const name = /^[^\s/]*/.exec(inner)![0];
      if (!name) throw new Error('Invalid tag name');
      const node: XmlNode = { name, attributes: parseAttributes(inner.slice(name.length).trim()), children: new Map(), text: '' };
      if (!parent) root = node;
      else if (parent.children.has(name)) parent.children.get(name)!.push(node);
      else parent.children.set(name, [node]);
      if (!selfClosing) stack.push(node);
    }
  }
  if (stack.length > 0) throw new Error('Unclosed tags remain');
  if (!root) throw new Error('No root XML node found');
  return { [root.name]: toJson(root) };
}

/** Null for bad XML, with the reason in the log. */
export function xmlParse(xml: unknown): Record<string, unknown> | null {
  if (xml === null || xml === undefined) return null;
  try {
    return parse(String(xml));
  } catch (error) {
    console.error(`Failed to parse XML: ${(error as Error).message}`);
    return null;
  }
}
