import { LitElement, html, nothing, type PropertyValues } from 'lit';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import { ApiError } from '../api/client';
import type { FixtureEntry } from '../api/types';
import { detectFormat } from '../lib/names';
import { describeError, type Failure } from '../lib/problems';
import { expectationPill } from '../lib/validation';
import { READ_ONLY_REASON, base, messageList, pill, readOnlyNote, whyOff } from './common';
import './fixture-edit';
import type { FixtureDoc } from './fixture-edit';
import './import';
import type { Imported } from './import';
import './problem';

/** A delete that the workbench refused because TestScripts use the fixture, with who uses it. */
interface Conflict {
  file: string;
  users: string[];
}

/**
 * The fixtures of a suite (ADR-0038): the files of its Example_Instances, who uses each, what each is meant to be. A fixture
 * nobody uses is shown as that – information, not an error – and one meant to be invalid is not flagged for being so.
 */
export class WbFixtures extends LitElement {
  static styles = [base];
  static properties = {
    api: { attribute: false },
    suite: { type: String },
    selected: { type: String },
    writable: { type: Boolean },
    cspNonce: { type: String },
    entries: { state: true },
    doc: { state: true },
    conflict: { state: true },
    loading: { state: true },
    failure: { state: true },
  };
  api: ApiClient = api;
  suite = '';
  /** The file to open, from the address; none for the list only. */
  selected = '';
  /** Whether the suite is below the workspace; if not, every control that writes is off. */
  writable = true;
  cspNonce: string | undefined;
  entries: FixtureEntry[] = [];
  doc: FixtureDoc | undefined;
  conflict: Conflict | undefined;
  loading = false;
  failure: Failure | undefined;

  protected willUpdate(changed: PropertyValues): void {
    if (changed.has('suite')) {
      this.doc = undefined;
      this.conflict = undefined;
      this.entries = [];
      if (this.suite !== '') void this.load().then(() => this.openSelected());
    } else if (changed.has('selected')) void this.openSelected();
  }

  private async load(): Promise<void> {
    this.loading = true;
    try {
      this.entries = await this.api.listFixtures(this.suite);
      this.failure = undefined;
    } catch (e) {
      this.failure = describeError(e);
    } finally {
      this.loading = false;
    }
  }

  render() {
    return html`<section>
        <h2>Fixtures of ${this.suite}</h2>
        ${this.writable ? nothing : readOnlyNote()}
        <wb-problem .failure=${this.failure}></wb-problem>
        ${this.entries.length === 0
          ? html`<p class="muted">${this.loading ? 'Reading…' : 'No fixture in this suite yet (its Example_Instances folder).'}</p>`
          : html`<table>
              <thead><tr><th>File</th><th>Resource</th><th>Claims</th><th>Meant to be</th><th>Used by</th><th>FHIR</th><th>Problems</th><th></th></tr></thead>
              <tbody>${this.entries.map((entry) => this.renderRow(entry))}</tbody>
            </table>`}
        ${this.conflict ? this.renderConflict(this.conflict) : nothing}
        <div class="row">
          <button class="primary new" ?disabled=${!this.writable} title=${this.writable ? '' : READ_ONLY_REASON} @click=${() => (this.doc = { text: '', format: 'json', writable: true })}>New / paste</button>
          <button @click=${() => void this.load()}>Reload</button>
          ${whyOff(this.writable)}
        </div>
        <h3>Add by</h3>
        <wb-import .api=${this.api} .disabled=${!this.writable} @import-text=${this.onImport}></wb-import>
      </section>
      ${this.doc ? html`<wb-fixture-edit .api=${this.api} .suite=${this.suite} .writable=${this.writable} .doc=${this.doc} .existing=${this.entries.map((e) => e.file)} .cspNonce=${this.cspNonce} @saved=${() => void this.load()} @close=${() => (this.doc = undefined)}></wb-fixture-edit>` : nothing}`;
  }

  private renderRow(entry: FixtureEntry) {
    return html`<tr>
      <td class="mono wrap">${entry.file}</td>
      <td>${entry.resourceType ? `${entry.resourceType}${entry.resourceId ? `/${entry.resourceId}` : ''}` : html`<span class="muted">–</span>`}</td>
      <td class="mono wrap">${entry.claims.length === 0 ? html`<span class="muted">none</span>` : messageList(entry.claims)}</td>
      <td>${pill(expectationPill(entry.expectation))}${entry.reason ? html`<div class="muted">${entry.reason}</div>` : nothing}</td>
      <td>
        ${entry.unused
          ? html`<span class="pill neutral unused" title="Information, not an error">unused</span>`
          : entry.usedBy.map((use) => html`<div>${use.testScript} <span class="muted">(${use.fixtureId}${use.places.length > 0 ? `: ${use.places.join(', ')}` : ''})</span></div>`)}
      </td>
      <td>${entry.versions.length === 0 ? html`<span class="muted">–</span>` : entry.versions.join(', ')}</td>
      <td>${messageList(entry.problems, 'bad')}</td>
      <td>
        <div class="row">
          <button class="open" @click=${() => this.open(entry.file)}>Open</button>
          <button class="danger" ?disabled=${!this.writable} title=${this.writable ? '' : READ_ONLY_REASON} @click=${() => this.deleteFile(entry.file, false)}>Delete</button>
        </div>
      </td>
    </tr>`;
  }

  private renderConflict(conflict: Conflict) {
    return html`<div class="box warn conflict" role="alert">
      <strong>${conflict.file} is used.</strong>
      ${messageList(conflict.users)}
      <p class="muted">Deleting it anyway makes those TestScripts fail with "No Example Instance found".</p>
      <div class="row">
        <button class="danger force" ?disabled=${!this.writable} title=${this.writable ? '' : READ_ONLY_REASON} @click=${() => this.deleteFile(conflict.file, true)}>Delete anyway</button>
        <button @click=${() => (this.conflict = undefined)}>Keep it</button>
      </div>
    </div>`;
  }

  private onImport(event: CustomEvent<Imported>): void {
    const { text, name } = event.detail;
    this.doc = { text, format: detectFormat(text), writable: true, importedName: name };
  }

  private async openSelected(): Promise<void> {
    if (this.suite !== '' && this.selected !== '') await this.open(this.selected);
  }

  private async open(file: string): Promise<void> {
    try {
      const detail = await this.api.getFixture(this.suite, file);
      this.doc = {
        file: detail.entry.file,
        text: detail.text,
        format: detail.entry.format,
        writable: detail.writable,
        expectation: detail.entry.expectation,
        reason: detail.entry.reason,
      };
      this.failure = undefined;
    } catch (e) {
      this.failure = describeError(e);
    }
  }

  private async deleteFile(file: string, force: boolean): Promise<void> {
    if (!force && !window.confirm(`Delete ${file} from the suite ${this.suite}?`)) return;
    try {
      await this.api.deleteFixture(this.suite, file, force);
      if (this.doc?.file === file) this.doc = undefined;
      this.conflict = undefined;
      this.failure = undefined;
      await this.load();
    } catch (e) {
      if (e instanceof ApiError && e.kind === 'conflict') {
        this.conflict = { file, users: e.problems.length > 0 ? e.problems : [e.message] };
        this.failure = undefined;
      } else {
        this.failure = describeError(e);
      }
    }
  }
}
customElements.define('wb-fixtures', WbFixtures);
