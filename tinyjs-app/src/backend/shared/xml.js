// A copy of packages/rpc-core-ts/src/xml.ts. Do not edit: run `npm run sync-template` in modules-ts.
const decodeEntities = (value        ) =>
  value.replace(/&amp;/g, '&').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"').replace(/&apos;/g, "'");

function parseAttributes(text        )                      {
  const attributes = new Map                ();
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

function toJson(node         )                          {
  const out                      = [];
  if (node.attributes.size > 0) out.push(['@attributes', Object.fromEntries(node.attributes)]);
  const text = node.text.trim();
  if (text) out.push(['#text', text]);
  for (const [name, nodes] of node.children) out.push([name, nodes.length === 1 ? toJson(nodes[0]) : nodes.map(toJson)]);
  return Object.fromEntries(out);
}

function parse(input        )                          {
  const xml = input.trim();
  const stack            = [];
  let root                 = null;
  let index = 0;

  /** The text from [start] to the next [mark], which it skips. */
  const readTo = (mark        , start        )         => {
    const end = xml.indexOf(mark, start);
    if (end < 0) throw new Error(`No '${mark}' after position ${index}`);
    index = end + mark.length;
    return xml.slice(start, end);
  };

  while (index < xml.length) {
    const parent                      = stack[stack.length - 1];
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
      const name = /^[^\s/]*/.exec(inner) [0];
      if (!name) throw new Error('Invalid tag name');
      const node          = { name, attributes: parseAttributes(inner.slice(name.length).trim()), children: new Map(), text: '' };
      if (!parent) root = node;
      else if (parent.children.has(name)) parent.children.get(name) .push(node);
      else parent.children.set(name, [node]);
      if (!selfClosing) stack.push(node);
    }
  }
  if (stack.length > 0) throw new Error('Unclosed tags remain');
  if (!root) throw new Error('No root XML node found');
  return { [root.name]: toJson(root) };
}

/** Null for bad XML, with the reason in the log. */
export function xmlParse(xml         )                                 {
  if (xml === null || xml === undefined) return null;
  try {
    return parse(String(xml));
  } catch (error) {
    console.error(`Failed to parse XML: ${(error         ).message}`);
    return null;
  }
}
