import { LitElement, html } from 'lit';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import { describeError, type Failure } from '../lib/problems';
import { READ_ONLY_REASON, base, readFileText, val, whyOff } from './common';
import './problem';

/** What was imported: the text, and the name of the file it came from. */
export interface Imported {
  text: string;
  name: string;
}

/**
 * Where text to add comes from besides typing or pasting it into the editor: a file of the computer (read in the browser
 * as text) or a JSON or XML file of the workspace (read by the workbench, which refuses anything outside it). Nothing is
 * written: the text goes to the editor, where it is checked (ADR-0034).
 */
export class WbImport extends LitElement {
  static styles = [base];
  static properties = { api: { attribute: false }, disabled: { type: Boolean }, path: { state: true }, failure: { state: true }, busy: { state: true } };
  api: ApiClient = api;
  /** Off in a suite that cannot be written: importing is adding. */
  disabled = false;
  path = '';
  failure: Failure | undefined;
  busy = false;

  render() {
    return html`<div class="row import">
        <label class="row">Upload a file <input type="file" ?disabled=${this.disabled} accept=".json,.xml,application/json,application/xml,text/xml" @change=${this.upload} /></label>
        <label class="row grow">
          or one of the workspace
          <input class="grow mono path" ?disabled=${this.disabled} placeholder="path below the workspace" .value=${this.path} @input=${(e: Event) => (this.path = val(e))} @keydown=${(e: KeyboardEvent) => e.key === 'Enter' && !this.disabled && void this.fromWorkspace()} />
        </label>
        <button class="from-workspace" ?disabled=${this.disabled || this.busy || this.path.trim() === ''} title=${this.disabled ? READ_ONLY_REASON : ''} @click=${this.fromWorkspace}>Read it</button>
        ${whyOff(!this.disabled)}
      </div>
      <wb-problem .failure=${this.failure}></wb-problem>`;
  }

  private emit(imported: Imported): void {
    this.dispatchEvent(new CustomEvent<Imported>('import-text', { detail: imported, bubbles: true, composed: true }));
  }

  private async upload(event: Event): Promise<void> {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    if (!file) return;
    try {
      this.emit({ text: await readFileText(file), name: file.name });
      this.failure = undefined;
    } catch (e) {
      this.failure = describeError(e);
    } finally {
      input.value = '';
    }
  }

  private async fromWorkspace(): Promise<void> {
    this.busy = true;
    try {
      const file = await this.api.workspaceFile(this.path.trim());
      this.emit({ text: file.text, name: file.name });
      this.failure = undefined;
    } catch (e) {
      this.failure = describeError(e);
    } finally {
      this.busy = false;
    }
  }
}
customElements.define('wb-import', WbImport);
