import { defaultKeymap, history, historyKeymap } from '@codemirror/commands';
import { json } from '@codemirror/lang-json';
import { xml } from '@codemirror/lang-xml';
import { bracketMatching } from '@codemirror/language';
import { Compartment, EditorState, StateEffect, StateField, type Extension, type Text } from '@codemirror/state';
import { Decoration, EditorView, keymap, lineNumbers, type DecorationSet } from '@codemirror/view';
import { LitElement, css, html, type PropertyValues } from 'lit';
import type { LineMarker } from '../lib/validation';
import { colours } from './common';
import { highlighting } from './highlight';

/** A line to mark – where a validator placed an issue; `active` is the one the author asked to see. */
export interface EditorMarker extends LineMarker {
  active?: boolean;
}

const setMarkers = StateEffect.define<readonly EditorMarker[]>();

function decorate(doc: Text, markers: readonly EditorMarker[]): DecorationSet {
  const ranges = markers
    .filter((marker) => marker.line >= 1 && marker.line <= doc.lines)
    .sort((a, b) => a.line - b.line)
    .map((marker) =>
      Decoration.line({
        class: `wb-mark wb-mark-${marker.severity}${marker.active ? ' wb-mark-active' : ''}`,
        attributes: { title: marker.message },
      }).range(doc.line(marker.line).from),
    );
  return Decoration.set(ranges, true);
}

const markerField = StateField.define<DecorationSet>({
  create: () => Decoration.none,
  update(decorations, transaction) {
    let next = decorations.map(transaction.changes);
    for (const effect of transaction.effects) if (effect.is(setMarkers)) next = decorate(transaction.state.doc, effect.value);
    return next;
  },
  provide: (field) => EditorView.decorations.from(field),
});

/**
 * CodeMirror 6 as an element: JSON and XML with highlighting, editable or read only. Text goes in and comes out as text –
 * a body is whatever the server sent, never markup (ADR-0031). CodeMirror inserts <style> elements, so the page's CSP has a
 * nonce for them; it is given to the editor here ({@code EditorView.cspNonce}). Lines can be marked (a validator's issues)
 * and shown ({@link WbEditor.reveal}).
 */
export class WbEditor extends LitElement {
  static styles = css`
    ${colours}
    :host {
      display: block;
    }
    .host {
      border: 1px solid color-mix(in srgb, currentColor 22%, transparent);
      border-radius: 5px;
      overflow: hidden;
    }
    .cm-editor {
      max-height: var(--editor-max-height, 24rem);
      background: Canvas;
      color: CanvasText;
    }
    /* CodeMirror's own colours for these are for a light page only */
    .host .cm-editor .cm-gutters {
      background: light-dark(#f5f5f5, #1f1f1f);
      color: light-dark(#6c6c6c, #a3a3a3);
      border-right-color: light-dark(#dddddd, #3a3a3a);
    }
    .host .cm-editor .cm-content {
      caret-color: CanvasText;
    }
    .cm-editor.cm-focused {
      outline: 2px solid color-mix(in srgb, var(--accent) 60%, transparent);
    }
    .cm-scroller {
      overflow: auto;
      font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
      font-size: 0.85rem;
    }
    .cm-line.wb-mark-fatal,
    .cm-line.wb-mark-error {
      background: color-mix(in srgb, var(--bad) 18%, transparent);
    }
    .cm-line.wb-mark-warning {
      background: color-mix(in srgb, var(--warn) 18%, transparent);
    }
    .cm-line.wb-mark-information {
      background: color-mix(in srgb, var(--accent) 12%, transparent);
    }
    .cm-line.wb-mark-active {
      outline: 2px solid color-mix(in srgb, var(--bad) 70%, transparent);
      outline-offset: -2px;
    }
  `;
  static properties = {
    value: { type: String },
    label: { type: String },
    language: { type: String },
    readonly: { type: Boolean },
    cspNonce: { type: String },
    markers: { attribute: false },
  };

  value = '';
  /** What the text is, for a screen reader: a label outside cannot name what is in here. */
  label = '';
  language: 'json' | 'xml' | 'text' = 'json';
  readonly = false;
  cspNonce: string | undefined;
  markers: readonly EditorMarker[] = [];

  private view: EditorView | undefined;
  private readonly languageSlot = new Compartment();
  private readonly editableSlot = new Compartment();
  private readonly labelSlot = new Compartment();

  render() {
    return html`<div class="host"></div>`;
  }

  protected firstUpdated(): void {
    const parent = this.renderRoot.querySelector('.host') as HTMLElement;
    const extensions: Extension[] = [
      lineNumbers(),
      history(),
      bracketMatching(),
      highlighting,
      markerField,
      keymap.of([...defaultKeymap, ...historyKeymap]),
      this.languageSlot.of(this.languageExtension()),
      this.editableSlot.of(this.editableExtension()),
      this.labelSlot.of(this.labelExtension()),
      EditorView.updateListener.of((update) => {
        if (update.docChanged) {
          this.value = update.state.doc.toString();
          this.dispatchEvent(new CustomEvent('editor-change', { detail: this.value, bubbles: true, composed: true }));
        }
      }),
    ];
    if (this.cspNonce) extensions.push(EditorView.cspNonce.of(this.cspNonce));
    this.view = new EditorView({ state: EditorState.create({ doc: this.value, extensions }), parent });
    if (this.markers.length > 0) this.view.dispatch({ effects: setMarkers.of(this.markers) });
  }

  protected updated(changed: PropertyValues): void {
    const view = this.view;
    if (!view) return;
    let replaced = false;
    if (changed.has('value') && view.state.doc.toString() !== this.value) {
      view.dispatch({ changes: { from: 0, to: view.state.doc.length, insert: this.value } });
      replaced = true;
    }
    if (changed.has('language')) view.dispatch({ effects: this.languageSlot.reconfigure(this.languageExtension()) });
    if (changed.has('readonly')) view.dispatch({ effects: this.editableSlot.reconfigure(this.editableExtension()) });
    if (changed.has('label')) view.dispatch({ effects: this.labelSlot.reconfigure(this.labelExtension()) });
    // the marks belong to the lines of the text they were given with; a text that is put in place has them anew
    if (changed.has('markers') || replaced) view.dispatch({ effects: setMarkers.of(this.markers) });
  }

  /** Scrolls to a line (1-based) and puts the cursor there; a line the text does not have is ignored. */
  reveal(line: number, col = 1): void {
    const view = this.view;
    if (!view || line < 1 || line > view.state.doc.lines) return;
    const at = view.state.doc.line(line);
    const anchor = Math.min(at.from + Math.max(col - 1, 0), at.to);
    view.dispatch({ selection: { anchor }, effects: EditorView.scrollIntoView(anchor, { y: 'center' }) });
    view.focus();
  }

  disconnectedCallback(): void {
    super.disconnectedCallback();
    this.view?.destroy();
    this.view = undefined;
  }

  private languageExtension(): Extension {
    return this.language === 'json' ? json() : this.language === 'xml' ? xml() : [];
  }

  private labelExtension(): Extension {
    return this.label === '' ? [] : EditorView.contentAttributes.of({ 'aria-label': this.label });
  }

  private editableExtension(): Extension {
    return [EditorView.editable.of(!this.readonly), EditorState.readOnly.of(this.readonly)];
  }
}
customElements.define('wb-editor', WbEditor);
