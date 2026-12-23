import { defaultKeymap, history, historyKeymap } from '@codemirror/commands';
import { json } from '@codemirror/lang-json';
import { xml } from '@codemirror/lang-xml';
import { bracketMatching } from '@codemirror/language';
import { Compartment, EditorState, type Extension } from '@codemirror/state';
import { EditorView, keymap, lineNumbers } from '@codemirror/view';
import { LitElement, css, html, type PropertyValues } from 'lit';
import { highlighting } from './highlight';

/**
 * CodeMirror 6 as an element: JSON and XML with highlighting, editable or read only. Text goes in and comes out as text –
 * a body is whatever the server sent, never markup (ADR-0031). CodeMirror inserts <style> elements, so the page's CSP has a
 * nonce for them; it is given to the editor here ({@code EditorView.cspNonce}).
 */
export class WbEditor extends LitElement {
  static styles = css`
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
    .cm-editor.cm-focused {
      outline: 2px solid color-mix(in srgb, #2563eb 60%, transparent);
    }
    .cm-scroller {
      overflow: auto;
      font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
      font-size: 0.85rem;
    }
  `;
  static properties = {
    value: { type: String },
    language: { type: String },
    readonly: { type: Boolean },
    cspNonce: { type: String },
  };

  value = '';
  language: 'json' | 'xml' | 'text' = 'json';
  readonly = false;
  cspNonce: string | undefined;

  private view: EditorView | undefined;
  private readonly languageSlot = new Compartment();
  private readonly editableSlot = new Compartment();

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
      keymap.of([...defaultKeymap, ...historyKeymap]),
      this.languageSlot.of(this.languageExtension()),
      this.editableSlot.of(this.editableExtension()),
      EditorView.updateListener.of((update) => {
        if (update.docChanged) {
          this.value = update.state.doc.toString();
          this.dispatchEvent(new CustomEvent('editor-change', { detail: this.value, bubbles: true, composed: true }));
        }
      }),
    ];
    if (this.cspNonce) extensions.push(EditorView.cspNonce.of(this.cspNonce));
    this.view = new EditorView({ state: EditorState.create({ doc: this.value, extensions }), parent });
  }

  protected updated(changed: PropertyValues): void {
    const view = this.view;
    if (!view) return;
    if (changed.has('value') && view.state.doc.toString() !== this.value) {
      view.dispatch({ changes: { from: 0, to: view.state.doc.length, insert: this.value } });
    }
    if (changed.has('language')) view.dispatch({ effects: this.languageSlot.reconfigure(this.languageExtension()) });
    if (changed.has('readonly')) view.dispatch({ effects: this.editableSlot.reconfigure(this.editableExtension()) });
  }

  disconnectedCallback(): void {
    super.disconnectedCallback();
    this.view?.destroy();
    this.view = undefined;
  }

  private languageExtension(): Extension {
    return this.language === 'json' ? json() : this.language === 'xml' ? xml() : [];
  }

  private editableExtension(): Extension {
    return [EditorView.editable.of(!this.readonly), EditorState.readOnly.of(this.readonly)];
  }
}
customElements.define('wb-editor', WbEditor);
