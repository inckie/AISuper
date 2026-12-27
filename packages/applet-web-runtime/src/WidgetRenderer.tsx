import { Component, Fragment, useMemo, useRef, type CSSProperties, type ReactNode } from 'react';
import {
  booleanOrNull,
  floatOrNull,
  parseColorOrNull,
  resolveDropdownOptions,
  resolveDynamicWidgets,
  resolveStyleRule,
  stringOrNull
} from './layoutUtils';
import type { JsonValue, StyleSheet, Widget, StyleRule } from './types';

interface RenderProps {
  widget: Widget;
  values: Record<string, JsonValue>;
  styleSheet?: StyleSheet | null;
  /** Text fields and dropdowns send a string as it was typed, switches a boolean and sliders a number. */
  onValueChange: (id: string, value: JsonValue) => void;
  onAction: (action: string, args: JsonValue[]) => void;
  onModuleCommand?: (moduleType: string, target: string, command: string, args: JsonValue[]) => void;
  parentDirection?: 'column' | 'row';
  focusRegistry?: Record<string, HTMLInputElement | null>;
}

function widgetBaseStyle(widget: Widget, style: StyleRule): CSSProperties {
  const textAlign = style.textAlign?.toLowerCase();
  const alignment = style.alignment?.toLowerCase();

  let alignSelf = undefined;
  if (alignment === 'start' || alignment === 'left') {
    alignSelf = 'flex-start';
  } else if (alignment === 'end' || alignment === 'right') {
    alignSelf = 'flex-end';
  } else if (alignment === 'center') {
    alignSelf = 'center';
  }

  const hasNoBreak =
    style.noBreak === true ||
    style.noWrap === true ||
    style.whiteSpace === 'nowrap' ||
    style.whiteSpace === 'no-wrap' ||
    (widget as any).noBreak === true ||
    widget.classes?.some((c) => ['no_break', 'no-break', 'nowrap', 'no-wrap'].includes(c.toLowerCase()));

  const whiteSpace = hasNoBreak
    ? 'nowrap'
    : (style.whiteSpace as any) ?? undefined;

  const textOverflow =
    style.overflow === 'ellipsis' || hasNoBreak ? 'ellipsis' : (style.overflow as any) ?? undefined;

  return {
    width: widget.fillMaxWidth ? '100%' : undefined,
    height: widget.fillMaxSize ? '100%' : undefined,
    minHeight: widget.classes?.includes('screen') ? '100%' : undefined,
    flex: widget.weight != null ? `${widget.weight} 1 0` : undefined,
    alignSelf,
    color: parseColorOrNull(style.textColor),
    background: parseColorOrNull(style.backgroundColor),
    borderRadius: style.cornerRadius ?? undefined,
    fontSize: style.fontSize ?? undefined,
    fontWeight: style.fontWeight ?? undefined,
    whiteSpace,
    textOverflow,
    overflow: hasNoBreak ? 'hidden' : undefined,
    textAlign:
      textAlign === 'center' || textAlign === 'right' || textAlign === 'left' || textAlign === 'justify'
        ? textAlign
        : undefined,
    padding:
      style.padding != null
        ? style.padding
        : style.paddingVertical != null || style.paddingHorizontal != null
          ? `${style.paddingVertical ?? 0}px ${style.paddingHorizontal ?? 0}px`
          : undefined,
    boxSizing: 'border-box'
  };
}

function textFieldActionKey(widget: Widget): string {
  if (widget.type !== 'TextField') return 'default';
  return (widget.imeAction ?? 'default').trim().toLowerCase();
}

/** Applets are written by others: a widget with a field of the wrong type is skipped, and the rest stays on screen. */
class WidgetBoundary extends Component<{ type: string; children: ReactNode }, { failed: boolean }> {
  state = { failed: false };

  static getDerivedStateFromError() {
    return { failed: true };
  }

  componentDidCatch(error: unknown) {
    console.warn(`Skipped a ${this.props.type} widget:`, error);
  }

  componentDidUpdate(previous: { children: ReactNode }, before: { failed: boolean }) {
    // A new snapshot may have repaired it.
    if (before.failed && previous.children !== this.props.children) this.setState({ failed: false });
  }

  render() {
    return this.state.failed ? null : this.props.children;
  }
}

export function WidgetRenderer(props: RenderProps): JSX.Element | null {
  return (
    <WidgetBoundary type={props.widget.type}>
      <WidgetContent {...props} />
    </WidgetBoundary>
  );
}

function WidgetContent({
  widget,
  values,
  styleSheet,
  onValueChange,
  onAction,
  onModuleCommand = () => {},
  parentDirection = 'column',
  focusRegistry
}: RenderProps): JSX.Element | null {
  const visible = widget.visibilityId ? booleanOrNull(values[widget.visibilityId]) ?? true : true;
  if (!visible) return null;

  const style = resolveStyleRule(widget, styleSheet);
  const baseStyle = widgetBaseStyle(widget, style);
  const focusMap = focusRegistry ?? {};

  switch (widget.type) {
    case 'Column': {
      const children = resolveDynamicWidgets(widget.children);
      const dynamic = widget.dynamicChildrenId ? resolveDynamicWidgets(values[widget.dynamicChildrenId]) : [];
      const allChildren = [...children, ...dynamic];
      return (
        <div
          style={{
            ...baseStyle,
            display: 'flex',
            flexDirection: 'column',
            gap: 8,
            overflowY: widget.isScrollable ? 'auto' : undefined
          }}
        >
          {allChildren.map((child, index) => (
            <Fragment key={`${child.id ?? child.type}-${index}`}>
              <WidgetRenderer
                widget={child}
                values={values}
                styleSheet={styleSheet}
                onValueChange={onValueChange}
                onAction={onAction}
                onModuleCommand={onModuleCommand}
                parentDirection="column"
                focusRegistry={focusMap}
              />
            </Fragment>
          ))}
        </div>
      );
    }

    case 'Row': {
      const children = resolveDynamicWidgets(widget.children);
      const dynamic = widget.dynamicChildrenId ? resolveDynamicWidgets(values[widget.dynamicChildrenId]) : [];
      const allChildren = [...children, ...dynamic];
      return (
        <div
          style={{
            ...baseStyle,
            display: 'flex',
            flexDirection: 'row',
            alignItems: 'center',
            gap: 8,
            overflowX: widget.isScrollable ? 'auto' : undefined
          }}
        >
          {allChildren.map((child, index) => (
            <Fragment key={`${child.id ?? child.type}-${index}`}>
              <WidgetRenderer
                widget={child}
                values={values}
                styleSheet={styleSheet}
                onValueChange={onValueChange}
                onAction={onAction}
                onModuleCommand={onModuleCommand}
                parentDirection="row"
                focusRegistry={focusMap}
              />
            </Fragment>
          ))}
        </div>
      );
    }

    case 'Table': {
      const rows = resolveDynamicWidgets(widget.rows?.length ? widget.rows : widget.children);
      const dynamic = widget.dynamicRowsId || widget.dynamicChildrenId
        ? resolveDynamicWidgets(values[widget.dynamicRowsId ?? widget.dynamicChildrenId!])
        : [];
      const allRows = [...rows, ...dynamic].filter(row => {
        return row.visibilityId ? booleanOrNull(values[row.visibilityId]) ?? true : true;
      });

      const columns = widget.columns ?? [];
      const isScrollable = widget.isScrollable ?? false;

      return (
        <div
          style={{
            ...baseStyle,
            overflowX: isScrollable ? 'auto' : undefined,
            overflowY: widget.scrollDirection === 'vertical' ? 'auto' : undefined,
            width: widget.fillMaxWidth ? '100%' : undefined
          }}
        >
          <table style={{ width: widget.fillMaxWidth ? '100%' : 'auto', borderCollapse: 'collapse' }}>
            <tbody>
              {allRows.map((row, rIdx) => {
                const cells = ('children' in row && Array.isArray((row as any).children))
                  ? resolveDynamicWidgets((row as any).children)
                  : [row];
                const visibleCells = cells.filter((c: Widget) => {
                  return c.visibilityId ? booleanOrNull(values[c.visibilityId]) ?? true : true;
                });
                const rowStyle = resolveStyleRule(row, styleSheet);
                const rowBg = parseColorOrNull(rowStyle.backgroundColor);
                const rowPadH = rowStyle.paddingHorizontal ?? rowStyle.padding;
                const rowPadV = rowStyle.paddingVertical ?? rowStyle.padding;
                const tdPadding = (rowPadV != null || rowPadH != null) ? `${rowPadV ?? 0}px ${rowPadH ?? 0}px` : 0;

                return (
                  <tr key={rIdx} style={{ backgroundColor: rowBg }}>
                    {visibleCells.map((cell: Widget, cIdx: number) => {
                      const colDef = columns[cIdx];
                      const colWidth = colDef?.width ? `${colDef.width}px` : undefined;
                      return (
                        <td
                          key={cIdx}
                          style={{
                            width: colWidth,
                            textAlign: (cell as any).align ?? undefined,
                            verticalAlign: 'middle',
                            padding: tdPadding
                          }}
                        >
                          <WidgetRenderer
                            widget={cell}
                            values={values}
                            styleSheet={styleSheet}
                            onValueChange={onValueChange}
                            onAction={onAction}
                            onModuleCommand={onModuleCommand}
                            parentDirection="row"
                            focusRegistry={focusMap}
                          />
                        </td>
                      );
                    })}
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      );
    }

    case 'TableRow': {
      const children = resolveDynamicWidgets(widget.children);
      return (
        <div
          style={{
            ...baseStyle,
            display: 'flex',
            flexDirection: 'row',
            alignItems: 'center',
            gap: 8
          }}
        >
          {children.map((child, index) => (
            <Fragment key={`${child.id ?? child.type}-${index}`}>
              <WidgetRenderer
                widget={child}
                values={values}
                styleSheet={styleSheet}
                onValueChange={onValueChange}
                onAction={onAction}
                onModuleCommand={onModuleCommand}
                parentDirection="row"
                focusRegistry={focusMap}
              />
            </Fragment>
          ))}
        </div>
      );
    }

    case 'Text': {
      const widgetId = widget.id ?? undefined;
      const displayText = widgetId ? stringOrNull(values[widgetId]) ?? widget.text ?? '' : widget.text ?? '';

      const alignRaw = widget.align ?? style.textAlign ?? '';
      const textAlignMap: Record<string, any> = {
        'center': 'center',
        'right': 'right',
        'end': 'right',
        'start': 'left',
        'left': 'left',
        'justify': 'justify'
      };
      if (alignRaw) {
         baseStyle.textAlign = textAlignMap[alignRaw.toLowerCase()] ?? baseStyle.textAlign;
      }

      return <div style={baseStyle}>{displayText}</div>;
    }

    case 'TextField': {
      const widgetId = widget.id ?? undefined;
      const value = widgetId ? stringOrNull(values[widgetId]) ?? '' : '';
      const imeAction = textFieldActionKey(widget);
      return (
        <input
          type={widget.password ? 'password' : 'text'}
          ref={(el) => {
            if (widgetId) {
              focusMap[widgetId] = el;
            }
          }}
          style={{
            ...baseStyle,
            width: '100%',
            minHeight: 36,
            border: '1px solid #334155',
            borderRadius: 8,
            background: parseColorOrNull(style.containerColor) ?? '#111827',
            color: baseStyle.color ?? '#e5e7eb'
          }}
          value={value}
          placeholder={widget.hint ?? ''}
          onChange={(event) => {
            if (widgetId) {
              onValueChange(widgetId, event.target.value);
            }
          }}
          onKeyDown={(event) => {
            if (event.key !== 'Enter') return;
            if (imeAction === 'next' && widget.nextFocusId) {
              focusMap[widget.nextFocusId]?.focus();
              return;
            }
            const actionName = widget.onImeAction ?? widget.imeAction;
            if (actionName) {
              onAction(actionName, []);
            }
          }}
        />
      );
    }

    case 'Button': {
      const showIcon = !!widget.icon;
      const showText = !style.iconOnly || !showIcon;
      const iconOnRight = style.iconPosition === 'end' || style.iconPosition === 'right';

      const content = (
        <div style={{ display: 'flex', alignItems: 'center', gap: 6, justifyContent: 'center' }}>
          {showIcon && !iconOnRight && (
            <img src={widget.icon!} alt="" style={{ width: 18, height: 18, objectFit: 'contain' }} />
          )}
          {showText && <span>{widget.text ?? 'Button'}</span>}
          {showIcon && iconOnRight && (
            <img src={widget.icon!} alt="" style={{ width: 18, height: 18, objectFit: 'contain' }} />
          )}
        </div>
      );

      return (
        <button
          style={{
            ...baseStyle,
            border: 'none',
            cursor: 'pointer',
            minHeight: 36,
            borderRadius: style.cornerRadius ?? 8,
            background: parseColorOrNull(style.containerColor ?? style.backgroundColor) ?? '#2563eb',
            color: parseColorOrNull(style.textColor) ?? '#ffffff',
            padding: style.padding ?? '8px 12px'
          }}
          onClick={() => onAction(widget.action ?? '', widget.actionArgs ?? [])}
        >
          {content}
        </button>
      );
    }

    case 'Image': {
      const widgetId = widget.id ?? undefined;
      const dataFromValues = widgetId ? stringOrNull(values[widgetId]) : null;
      const imageModel = dataFromValues || widget.data?.trim() || widget.url || '';
      if (!imageModel) return null;
      return (
        <img
          src={imageModel}
          alt={widget.description ?? 'image'}
          style={{
            ...baseStyle,
            width: widget.fillMaxWidth ? '100%' : 64,
            height: widget.fillMaxWidth ? undefined : 64,
            maxHeight: widget.fillMaxWidth ? 300 : undefined,
            objectFit: 'contain'
          }}
        />
      );
    }

    case 'AudioPlayer': {
      const prefix = `${widget.player}.media`;
      const phase = stringOrNull(values[`${prefix}.state`]) ?? 'idle';
      const positionMs = Math.max(0, Number(values[`${prefix}.positionMs`] ?? 0) || 0);
      const rawDuration = Number(values[`${prefix}.durationMs`] ?? 0);
      const durationMs = Number.isFinite(rawDuration) && rawDuration > 0 ? rawDuration : null;
      const title = stringOrNull(values[`${prefix}.title`]) ?? widget.title ?? 'Audio Player';
      const subtitle = stringOrNull(values[`${prefix}.subtitle`]);
      const artworkUrl = stringOrNull(values[`${prefix}.artworkUrl`]);
      const errorText = stringOrNull(values[`${prefix}.error`]);
      const isLive = durationMs === null && (phase === 'playing' || phase === 'paused' || phase === 'loading');
      const isActivePlayback = phase === 'playing' || phase === 'loading';
      const formatTime = (ms: number) => {
        const total = Math.floor(Math.max(0, ms) / 1000);
        const h = Math.floor(total / 3600);
        const m = String(Math.floor((total % 3600) / 60)).padStart(2, '0');
        const s = String(total % 60).padStart(2, '0');
        return h > 0 ? `${h}:${m}:${s}` : `${m}:${s}`;
      };
      const badgeLabel =
        phase === 'playing' ? (isLive ? 'LIVE' : 'Playing')
        : phase === 'loading' ? 'Buffering…'
        : phase === 'paused' ? 'Paused'
        : phase === 'error' ? 'Error'
        : phase === 'ready' ? 'Ready'
        : 'Idle';
      const accentColor = parseColorOrNull(styleSheet?.tokens?.accentColor) ?? '#2563eb';
      return (
        <div style={{ ...baseStyle, display: 'flex', flexDirection: 'column', gap: 10 }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
            {artworkUrl ? (
              <img
                src={artworkUrl}
                alt={title}
                style={{ width: 52, height: 52, borderRadius: 12, objectFit: 'cover', flexShrink: 0 }}
              />
            ) : (
              <div style={{
                width: 52,
                height: 52,
                borderRadius: 12,
                background: 'rgba(37,99,235,0.14)',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center',
                flexShrink: 0
              }}>
                <svg width="22" height="22" viewBox="0 0 22 22" fill={accentColor}>
                  <rect x="4" y="6" width="3.5" height="10" rx="1.75" />
                  <rect x="9.25" y="1.5" width="3.5" height="19" rx="1.75" />
                  <rect x="14.5" y="4.5" width="3.5" height="13" rx="1.75" />
                </svg>
              </div>
            )}
            <div style={{ flex: 1, minWidth: 0 }}>
              <div style={{ fontWeight: 600, fontSize: 15, overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                {title}
              </div>
              {subtitle && (
                <div style={{ fontSize: 12, opacity: 0.7, overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                  {subtitle}
                </div>
              )}
            </div>
            <button
              aria-label={isActivePlayback ? 'Pause' : 'Play'}
              onClick={() => onModuleCommand('audioPlayer', widget.player, isActivePlayback ? 'pause' : 'play', [])}
              style={{
                width: 44,
                height: 44,
                border: 'none',
                borderRadius: isActivePlayback ? 14 : 22,
                background: accentColor,
                color: '#fff',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center',
                cursor: 'pointer',
                flexShrink: 0
              }}
            >
              {phase === 'loading' ? (
                <span style={{ fontSize: 14 }}>…</span>
              ) : phase === 'playing' ? (
                <svg width="16" height="16" viewBox="0 0 16 16" fill="#fff">
                  <rect x="3" y="1" width="4" height="14" rx="1.2" />
                  <rect x="9" y="1" width="4" height="14" rx="1.2" />
                </svg>
              ) : (
                <svg width="16" height="16" viewBox="0 0 16 16" fill="#fff">
                  <path d="M3.5 2L14 8L3.5 14Z" />
                </svg>
              )}
            </button>
          </div>
          {errorText && (
            <div style={{ color: '#dc2626', fontSize: 12 }}>{errorText}</div>
          )}
          {durationMs !== null ? (
            <div style={{ display: 'flex', flexDirection: 'column', gap: 2 }}>
              <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                <button
                  aria-label="Stop"
                  disabled={phase === 'idle'}
                  onClick={() => onModuleCommand('audioPlayer', widget.player, 'stop', [])}
                  style={{
                    width: 32,
                    height: 32,
                    border: 'none',
                    borderRadius: 16,
                    background: 'rgba(15,23,42,0.10)',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    cursor: phase === 'idle' ? 'default' : 'pointer',
                    opacity: phase === 'idle' ? 0.4 : 1,
                    flexShrink: 0
                  }}
                >
                  <svg width="11" height="11" viewBox="0 0 11 11" fill="currentColor">
                    <rect width="11" height="11" rx="2" />
                  </svg>
                </button>
                <button
                  style={{ fontSize: 11, border: 'none', background: 'transparent', cursor: 'pointer', opacity: 0.7, padding: '2px 4px' }}
                  onClick={() => onModuleCommand('audioPlayer', widget.player, 'seek', [Math.max(0, positionMs - 15000)])}
                >-15s</button>
                <input
                  type="range"
                  min={0}
                  max={durationMs}
                  value={Math.min(positionMs, durationMs)}
                  onChange={(event) => onModuleCommand('audioPlayer', widget.player, 'seek', [Number(event.target.value)])}
                  style={{ flex: 1 }}
                />
                <button
                  style={{ fontSize: 11, border: 'none', background: 'transparent', cursor: 'pointer', opacity: 0.7, padding: '2px 4px' }}
                  onClick={() => onModuleCommand('audioPlayer', widget.player, 'seek', [Math.min(durationMs, positionMs + 15000)])}
                >+15s</button>
              </div>
              <div style={{ display: 'flex', justifyContent: 'space-between', paddingLeft: 76, paddingRight: 36, fontSize: 11, opacity: 0.7 }}>
                <span>{formatTime(positionMs)}</span>
                <span>{formatTime(durationMs)}</span>
              </div>
            </div>
          ) : (
            <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
              <button
                aria-label="Stop"
                disabled={phase === 'idle'}
                onClick={() => onModuleCommand('audioPlayer', widget.player, 'stop', [])}
                style={{
                  width: 34,
                  height: 34,
                  border: 'none',
                  borderRadius: 17,
                  background: 'rgba(15,23,42,0.10)',
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  cursor: phase === 'idle' ? 'default' : 'pointer',
                  opacity: phase === 'idle' ? 0.4 : 1,
                  flexShrink: 0
                }}
              >
                <svg width="11" height="11" viewBox="0 0 11 11" fill="currentColor">
                  <rect width="11" height="11" rx="2" />
                </svg>
              </button>
              <span style={{ fontSize: 11, opacity: 0.7 }}>
                {phase === 'loading' ? 'Connecting…'
                  : phase === 'playing' || phase === 'paused' ? formatTime(positionMs)
                  : phase === 'error' ? 'Playback failed'
                  : 'Ready'}
              </span>
              <div style={{
                flex: 1,
                height: 3,
                borderRadius: 999,
                background: phase === 'playing' || phase === 'loading' ? 'rgba(37,99,235,0.35)' : 'rgba(15,23,42,0.12)'
              }} />
              <span style={{
                display: 'inline-flex',
                alignItems: 'center',
                gap: 5,
                fontSize: 10,
                fontWeight: 600,
                padding: '3px 8px',
                borderRadius: 999,
                background: phase === 'error' ? 'rgba(220,38,38,0.14)' : phase === 'playing' ? 'rgba(37,99,235,0.14)' : 'rgba(15,23,42,0.08)',
                color: phase === 'error' ? '#dc2626' : phase === 'playing' ? accentColor : 'inherit'
              }}>
                {phase === 'playing' && (
                  <span style={{ width: 6, height: 6, borderRadius: 3, background: accentColor }} />
                )}
                {badgeLabel}
              </span>
            </div>
          )}
        </div>
      );
    }

    case 'Dropdown': {
      const options = resolveDropdownOptions(widget, values);
      const widgetId = widget.id ?? undefined;
      const selectedValue = widgetId ? stringOrNull(values[widgetId]) ?? '' : '';
      return (
        <select
          style={{
            ...baseStyle,
            minHeight: 36,
            borderRadius: 8,
            border: '1px solid #334155',
            background: parseColorOrNull(style.containerColor) ?? '#111827',
            color: baseStyle.color ?? '#e5e7eb'
          }}
          value={selectedValue}
          onChange={(event) => {
            const newValue = event.target.value;
            if (widgetId) {
              onValueChange(widgetId, newValue);
            }
            if (widget.onChangeAction) {
              onAction(widget.onChangeAction, [newValue]);
            }
          }}
        >
          <option value="">{widget.hint ?? 'Select'}</option>
          {options.map((option) => (
            <option key={option.value} value={option.value}>
              {option.label ?? option.value}
            </option>
          ))}
        </select>
      );
    }

    case 'Switch': {
      const widgetId = widget.id ?? undefined;
      const checked = widgetId ? booleanOrNull(values[widgetId]) ?? (widget.checked ?? false) : widget.checked ?? false;
      const shouldGrow = widget.weight != null || widget.fillMaxWidth;
      return (
        <div
          style={{
            ...baseStyle,
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            gap: 8,
            flex: widget.weight != null ? `${widget.weight} 1 0` : baseStyle.flex
          }}
        >
          <span style={{ flex: shouldGrow ? 1 : 'none' }}>{widget.text ?? ''}</span>
          <label className="switch">
            <input
              type="checkbox"
              checked={checked}
              onChange={(event) => {
                const isChecked = event.target.checked;
                if (widgetId) {
                  onValueChange(widgetId, isChecked);
                }
                if (widget.onChangeAction) {
                  onAction(widget.onChangeAction, widget.actionArgs ? [...widget.actionArgs, isChecked] : [isChecked]);
                }
              }}
            />
            <span className="slider"></span>
          </label>
        </div>
      );
    }

    case 'Spinner': {
      return <div className="spinner" style={baseStyle} />;
    }

    case 'Progress': {
      const progress = widget.progressId ? floatOrNull(values[widget.progressId]) ?? widget.progress : widget.progress;
      const clamped = typeof progress === 'number' ? Math.max(0, Math.min(1, progress)) : undefined;
      if (widget.indeterminate || clamped == null) {
        return <div className="progress-indeterminate" style={baseStyle} />;
      }
      return <progress style={{ ...baseStyle, width: '100%' }} value={clamped} max={1} />;
    }

    case 'Slider': {
      const widgetId = widget.id ?? undefined;
      const min = widget.min ?? 0;
      const max = widget.max != null && widget.max > min ? widget.max : 100;
      const step = widget.step ?? 1;
      const rawValue = widgetId ? floatOrNull(values[widgetId]) ?? widget.value ?? min : widget.value ?? min;
      const currentValue = Math.min(Math.max(rawValue, min), max);
      const accentColor = parseColorOrNull(style.containerColor) ?? parseColorOrNull(style.backgroundColor);

      return (
        <div
          style={{
            ...baseStyle,
            display: 'flex',
            alignItems: 'center',
            gap: 12,
            width: widget.fillMaxWidth ? '100%' : undefined,
            flex: widget.weight != null ? `${widget.weight} 1 0` : baseStyle.flex
          }}
        >
          <input
            type="range"
            min={min}
            max={max}
            step={step}
            value={currentValue}
            style={{
              flex: 1,
              accentColor,
              cursor: 'pointer'
            }}
            onChange={(event) => {
              const numVal = parseFloat(event.target.value);
              if (widgetId) {
                onValueChange(widgetId, numVal);
              }
              if (widget.onChangeAction) {
                onAction(widget.onChangeAction, widget.actionArgs ? [...widget.actionArgs, numVal] : [numVal]);
              }
            }}
          />
          <span
            style={{
              minWidth: 36,
              textAlign: 'right',
              fontVariantNumeric: 'tabular-nums',
              fontSize: '0.875rem',
              color: parseColorOrNull(style.textColor)
            }}
          >
            {currentValue}
          </span>
        </div>
      );
    }

    default:
      return parentDirection === 'row' ? <span /> : null;
  }
}

export function useFocusRegistry(): Record<string, HTMLInputElement | null> {
  return useRef<Record<string, HTMLInputElement | null>>({}).current;
}

export function useFrameworkLabel(framework: string | undefined): string {
  return useMemo(() => (framework?.trim() ? framework : 'Rikka'), [framework]);
}

