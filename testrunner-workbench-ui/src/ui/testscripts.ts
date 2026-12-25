import { LitElement, html, nothing, type PropertyValues } from 'lit';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import type { TestScriptEntry } from '../api/types';
import { detectFormat } from '../lib/names';
import { describeError, type Failure } from '../lib/problems';
import { checkPill } from '../lib/validation';
import { READ_ONLY_REASON, base, pill, readOnlyNote, whyOff } from './common';
import './import';
import type { Imported } from './import';
import './problem';
import type { TestScriptDoc } from './testscript-edit';
import './testscript-edit';

/**
 * The TestScripts of a suite (ADR-0034): each read and checked, none validated unless asked – a list that said nothing
 * about validation never shows "valid". A new one is typed, pasted, uploaded or read from the workspace into the editor.
 */
export class WbTestScripts extends LitElement {
  static styles = [base];
  static properties = {
    api: { attribute: false },
    suite: { type: String },
    writable: { type: Boolean },
    cspNonce: { type: String },
    entries: { state: true },
    doc: { state: true },
    loading: { state: true },
    failure: { state: true },
  };
  api: ApiClient = api;
  suite = '';
  /** Whether the suite is below the workspace; if not, every control that writes is off. */
  writable = true;
  cspNonce: string | undefined;
  entries: TestScriptEntry[] = [];
  doc: TestScriptDoc | undefined;
  loading = false;
  failure: Failure | undefined;

  protected willUpdate(changed: PropertyValues): void {
    if (changed.has('suite')) {
      this.doc = undefined;
      this.entries = [];
      if (this.suite !== '') void this.load();
    }
  }

  private async load(): Promise<void> {
    this.loading = true;
    try {
      this.entries = await this.api.listTestScripts(this.suite);
      this.failure = undefined;
    } catch (e) {
      this.failure = describeError(e);
    } finally {
      this.loading = false;
    }
  }

  render() {
    return html`<section>
        <h2>TestScripts of ${this.suite}</h2>
        ${this.writable ? nothing : readOnlyNote()}
        <wb-problem .failure=${this.failure}></wb-problem>
        ${this.entries.length === 0
          ? html`<p class="muted">${this.loading ? 'Reading…' : 'No TestScript in this suite yet.'}</p>`
          : html`<table>
              <thead><tr><th>State</th><th>File</th><th>Name</th><th>FHIR</th><th>Tests</th><th>First problem</th><th></th></tr></thead>
              <tbody>${this.entries.map((entry) => this.renderRow(entry))}</tbody>
            </table>
            <p class="muted">The state is the read and the check, as a run would do them before it sends. Validation is asked for in the editor.</p>`}
        <div class="row">
          <button class="primary new" ?disabled=${!this.writable} title=${this.writable ? '' : READ_ONLY_REASON} @click=${() => (this.doc = { text: '', format: 'json', writable: true })}>New / paste</button>
          <button @click=${() => void this.load()}>Reload</button>
          ${whyOff(this.writable)}
        </div>
        <h3>Add by</h3>
        <wb-import .api=${this.api} .disabled=${!this.writable} @import-text=${this.onImport}></wb-import>
      </section>
      ${this.doc ? html`<wb-testscript-edit .api=${this.api} .suite=${this.suite} .writable=${this.writable} .doc=${this.doc} .existing=${this.entries.map((e) => e.file)} .cspNonce=${this.cspNonce} @saved=${() => void this.load()} @close=${() => (this.doc = undefined)}></wb-testscript-edit>` : nothing}`;
  }

  private renderRow(entry: TestScriptEntry) {
    const detail = entry.message ?? '';
    const counts = [entry.problems > 0 ? `${entry.problems} problem${entry.problems === 1 ? '' : 's'}` : undefined, entry.warnings > 0 ? `${entry.warnings} warning${entry.warnings === 1 ? '' : 's'}` : undefined].filter(Boolean).join(', ');
    return html`<tr>
      <td>${pill(checkPill(entry.state))}</td>
      <td class="mono wrap">${entry.file}</td>
      <td>
        ${entry.name ?? html`<span class="muted">–</span>`}
        ${entry.destinations.length > 1 ? html`<div class="muted several">${entry.destinations.length} servers: destinations ${entry.destinations.join(', ')}</div>` : nothing}
      </td>
      <td>${entry.version ?? html`<span class="muted">–</span>`}</td>
      <td>${entry.tests}</td>
      <td class="wrap">${detail}${counts ? html`<div class="muted">${counts}</div>` : nothing}</td>
      <td>
        <div class="row">
          <button class="open" @click=${() => this.open(entry.file)}>Open</button>
          <button class="danger" ?disabled=${!this.writable} title=${this.writable ? '' : READ_ONLY_REASON} @click=${() => this.deleteFile(entry.file)}>Delete</button>
        </div>
      </td>
    </tr>`;
  }

  private onImport(event: CustomEvent<Imported>): void {
    const { text, name } = event.detail;
    this.doc = { text, format: detectFormat(text), writable: true, importedName: name };
  }

  private async open(file: string): Promise<void> {
    try {
      const opened = await this.api.getTestScript(this.suite, file);
      this.doc = { file: opened.file, text: opened.text, format: opened.format, writable: opened.writable };
      this.failure = undefined;
    } catch (e) {
      this.failure = describeError(e);
    }
  }

  private async deleteFile(file: string): Promise<void> {
    if (!window.confirm(`Delete ${file} from the suite ${this.suite}? The file is removed.`)) return;
    try {
      await this.api.deleteTestScript(this.suite, file);
      if (this.doc?.file === file) this.doc = undefined;
      this.failure = undefined;
      await this.load();
    } catch (e) {
      this.failure = describeError(e);
    }
  }
}
customElements.define('wb-testscripts', WbTestScripts);
