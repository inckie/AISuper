import { useState, type CSSProperties } from 'react';
import type { AppletPermissionList, Grant, MethodDescriptor } from '@aisuper/rpc-core';

const GRANTS: Array<[Grant, string]> = [
  ['allow', 'Allow'],
  ['ask', 'Ask'],
  ['deny', "Don't allow"],
];

// The colours come from the page around it, so the panel fits a light and a dark one.
const line: CSSProperties = { borderTop: '1px solid rgba(128, 128, 128, 0.35)', padding: '8px 0' };
const small: CSSProperties = { fontSize: 11, opacity: 0.75 };
const badge = (color: string): CSSProperties => ({ fontSize: 10, padding: '0 5px', marginLeft: 6, borderRadius: 4, border: `1px solid ${color}`, color });

/** Like `httpGet(url, headers?)`. */
const signature = (method: MethodDescriptor): string =>
  `${method.name}(${method.parameters.map((it) => (it.required === false ? `${it.name}?` : it.name)).join(', ')})`;

function MethodRow({ method }: { method: MethodDescriptor }) {
  return (
    <div style={{ padding: '3px 0' }}>
      <code style={{ fontSize: 12, overflowWrap: 'anywhere' }}>{signature(method)}</code>
      {method.sensitivity === 'destructive' && <span style={badge('#ef4444')}>destructive</span>}
      {method.sensitivity === 'sensitive' && <span style={badge('#d97706')}>sensitive</span>}
      {method.description && <div style={small}>{method.description}</div>}
    </div>
  );
}

interface PermissionsPanelProps {
  applets: AppletPermissionList[];
  onChange: (appletId: string, permission: string, grant: Grant) => void;
}

/** What each applet may do, and what its modules offer. The web client and FluentOS show it. */
export function PermissionsPanel({ applets, onChange }: PermissionsPanelProps) {
  const [openId, setOpenId] = useState<string | null>(null);
  if (applets.length === 0) return <p style={small}>No applet has run yet. An applet appears here once you open it.</p>;
  return (
    <div>
      {applets.map((applet) => (
        <div key={applet.id} style={line}>
          <button
            type="button"
            aria-expanded={openId === applet.id}
            onClick={() => setOpenId(openId === applet.id ? null : applet.id)}
            style={{ background: 'none', border: 0, padding: 0, color: 'inherit', font: 'inherit', textAlign: 'left', width: '100%', cursor: 'pointer' }}
          >
            <strong>{applet.name}</strong>
            <div style={small}>
              {applet.permissions.length === 0
                ? 'Needs no permission'
                : applet.permissions.map((it) => `${it.label}: ${GRANTS.find(([grant]) => grant === it.grant)?.[1]}`).join(' · ')}
            </div>
          </button>
          {openId === applet.id && (
            <div>
              {applet.permissions.map((item) => (
                <div key={item.id} style={{ padding: '8px 0' }}>
                  <div style={{ overflowWrap: 'anywhere' }}>{item.label.charAt(0).toUpperCase() + item.label.slice(1)}</div>
                  <div role="radiogroup" aria-label={item.label} style={{ display: 'flex', gap: 12, marginTop: 4 }}>
                    {GRANTS.map(([grant, text]) => (
                      <label key={grant} style={{ display: 'flex', alignItems: 'center', gap: 4, width: 'auto', margin: 0, fontSize: 12 }}>
                        <input
                          type="radio"
                          name={`${applet.id} ${item.id}`}
                          checked={item.grant === grant}
                          onChange={() => onChange(applet.id, item.id, grant)}
                          style={{ width: 'auto', margin: 0 }}
                        />
                        {item.sensitivity === 'destructive' && grant === 'ask' ? 'Ask every time' : text}
                      </label>
                    ))}
                  </div>
                </div>
              ))}
              {applet.modules.map((module) => (
                <details key={module.name} style={{ padding: '4px 0' }}>
                  <summary style={{ cursor: 'pointer' }}>
                    {module.name} <span style={small}>({module.methods.length})</span>
                  </summary>
                  <div style={{ paddingLeft: 12 }}>
                    {module.methods.map((method) => <MethodRow key={method.name} method={method} />)}
                  </div>
                </details>
              ))}
            </div>
          )}
        </div>
      ))}
    </div>
  );
}
