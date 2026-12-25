import { LitElement, html, nothing } from 'lit';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import type { IgEntry, ServerProfile, SuiteIgs, SuiteView, TestScriptEntry } from '../api/types';
import { MAX_DESTINATION, describeMapping, destinationRows, mappingOf, unmappedIndexes } from '../lib/destinations';
import { describeError, type Failure } from '../lib/problems';
import { base, checked, val } from './common';
import './problem';

interface SuiteForm {
  isNew: boolean;
  name: string;
  path: string;
  fhirVersion: string;
  server: string;
  note: string;
  igs: string[];
  /** The server profile of each `TestScript.destination` index (ADR-0019), by the index as text. */
  fhirServers: Record<string, string>;
  /** An index the person added by hand, that no TestScript names yet. */
  extra: number[];
}

function toForm(s: SuiteView): SuiteForm {
  return { isNew: false, name: s.name, path: s.path, fhirVersion: s.fhirVersion, server: s.server ?? '', note: s.note ?? '', igs: [...s.igs], fhirServers: { ...s.fhirServers }, extra: [] };
}

/**
 * The suites in use (ADR-0032, ADR-0036): a folder of TestScripts, the IGs it is validated against – in this order – and the
 * server it runs against. Binding an IG here is what makes it a <code>suites[n].igs</code> of a run.
 */
export class WbSuites extends LitElement {
  static styles = [base];
  static properties = {
    api: { attribute: false },
    suites: { state: true },
    igs: { state: true },
    servers: { state: true },
    form: { state: true },
    resolved: { state: true },
    resolving: { state: true },
    entries: { state: true },
    newDestination: { state: true },
    failure: { state: true },
  };
  api: ApiClient = api;
  suites: SuiteView[] = [];
  igs: IgEntry[] = [];
  servers: ServerProfile[] = [];
  form: SuiteForm | undefined;
  resolved: Record<string, SuiteIgs> = {};
  resolving: string | undefined;
  /** The TestScripts of the suite being edited: they say which destinations it needs mapped. */
  entries: TestScriptEntry[] = [];
  newDestination = '';
  failure: Failure | undefined;

  connectedCallback(): void {
    super.connectedCallback();
    void this.load();
  }

  private async load(): Promise<void> {
    try {
      [this.suites, this.igs, this.servers] = await Promise.all([this.api.listSuites(), this.api.listIgs(), this.api.listServers()]);
    } catch (e) {
      this.failure = describeError(e);
    }
  }

  render() {
    return html`<section>
        <h2>Suites</h2>
        <wb-problem .failure=${this.failure}></wb-problem>
        ${this.suites.length === 0
          ? html`<p class="muted">No suite yet. A suite is a folder of TestScripts (Test_Scripts, Example_Instances) with the IGs it is validated against.</p>`
          : html`<table>
              <thead><tr><th>Name</th><th>Folder</th><th>FHIR</th><th>IGs</th><th>Server</th><th></th></tr></thead>
              <tbody>
                ${this.suites.map(
                  (s) => html`<tr>
                    <td>${s.name}</td>
                    <td class="mono wrap">${s.path} ${s.exists ? nothing : html`<span class="warn">(does not exist yet)</span>`}</td>
                    <td>${s.fhirVersion}</td>
                    <td>${s.igs.length === 0 ? html`<span class="muted">none</span>` : s.igs.join(', ')}</td>
                    <td>
                      ${s.server ?? html`<span class="muted">not set</span>`}
                      ${Object.keys(s.fhirServers).length > 0 ? html`<div class="muted destinations">${describeMapping(s.fhirServers)}</div>` : nothing}
                    </td>
                    <td>
                      <div class="row">
                        <button ?disabled=${this.resolving === s.name} @click=${() => this.resolve(s.name)}>${this.resolving === s.name ? 'Resolving…' : 'Resolve IGs'}</button>
                        <button @click=${() => this.edit(s)}>Edit</button>
                        <button class="danger" @click=${() => this.deleteEntry(s)}>Delete</button>
                      </div>
                    </td>
                  </tr>`,
                )}
              </tbody>
            </table>`}
        <p><button class="primary" @click=${() => this.edit(undefined)}>New suite</button></p>
      </section>
      ${this.form ? this.renderForm(this.form) : nothing} ${Object.values(this.resolved).map((r) => this.renderResolved(r))}`;
  }

  private renderForm(f: SuiteForm) {
    const set = (change: Partial<SuiteForm>): void => {
      this.form = { ...f, ...change };
    };
    const move = (id: string, by: number): void => {
      const igs = [...f.igs];
      const at = igs.indexOf(id);
      const to = at + by;
      if (at < 0 || to < 0 || to >= igs.length) return;
      [igs[at], igs[to]] = [igs[to] as string, igs[at] as string];
      set({ igs });
    };
    return html`<form @submit=${(e: Event) => e.preventDefault()}>
      <h2>${f.isNew ? 'New suite' : `Suite ${f.name}`}</h2>
      ${f.isNew ? html`<label for="name">Name (the name of the folder if empty)</label><input id="name" class="wide mono" .value=${f.name} @input=${(e: Event) => set({ name: val(e) })} />` : nothing}
      <label for="path">Folder – relative to the workspace, or absolute</label>
      <input id="path" class="wide mono" .value=${f.path} @input=${(e: Event) => set({ path: val(e) })} />
      <label for="fhir-version">FHIR version</label>
      <select id="fhir-version" .value=${f.fhirVersion} @change=${(e: Event) => set({ fhirVersion: val(e) })}>
        ${['AUTO', 'R4', 'R5'].map((v) => html`<option ?selected=${v === f.fhirVersion}>${v}</option>`)}
      </select>
      <label for="server">Server it runs against</label>
      <select id="server" .value=${f.server} @change=${(e: Event) => set({ server: val(e) })}>
        <option value="">not set</option>
        ${this.servers.map((s) => html`<option value=${s.id} ?selected=${s.id === f.server}>${s.name}</option>`)}
      </select>
      <label for="note">Note</label><input id="note" class="wide" .value=${f.note} @input=${(e: Event) => set({ note: val(e) })} />
      <h3>IGs it is validated against</h3>
      ${this.igs.length === 0 ? html`<p class="muted">There is no IG to bind: <a href="#/igs">add one</a> first.</p>` : nothing}
      <ul class="plain">
        ${this.igs.map(
          (ig) => html`<li class="row">
            <label class="row"><input type="checkbox" .checked=${f.igs.includes(ig.id)} @change=${(e: Event) => set({ igs: checked(e) ? [...f.igs, ig.id] : f.igs.filter((i) => i !== ig.id) })} /> ${ig.name} <span class="muted mono">${ig.source.package ?? ig.source.path}</span></label>
            ${f.igs.includes(ig.id) ? html`<button @click=${() => move(ig.id, -1)} title="Earlier">↑</button><button @click=${() => move(ig.id, 1)} title="Later">↓</button>` : nothing}
          </li>`,
        )}
      </ul>
      <p class="muted">A change of the IGs of a suite is another validator when it runs: it starts once (5–7 s, about 1 GB).</p>
      ${this.renderDestinations(f, set)}
      <p class="row"><button class="primary" @click=${this.save}>Save</button><button @click=${() => (this.form = undefined)}>Cancel</button></p>
    </form>`;
  }

  /**
   * The servers of the destinations (ADR-0019): a TestScript can address several servers by <code>TestScript.destination</code> index. The suite
   * maps each index to a server; a TestScript that names more than one index needs every one of them mapped, else a run reports it as an error.
   */
  private renderDestinations(f: SuiteForm, set: (change: Partial<SuiteForm>) => void) {
    const rows = destinationRows(this.entries, f.fhirServers);
    for (const index of f.extra) if (!rows.some((r) => r.index === index)) rows.push({ index, files: [], server: '' });
    rows.sort((a, b) => a.index - b.index);
    const missing = unmappedIndexes(this.entries, f.fhirServers);
    const change = (index: number, server: string): void => {
      const next = mappingOf(rows.map((r) => (r.index === index ? { ...r, server } : r)));
      set({ fhirServers: next });
    };
    const add = (): void => {
      const index = Number(this.newDestination);
      if (!Number.isInteger(index) || index < 1 || index > MAX_DESTINATION || rows.some((r) => r.index === index)) return;
      this.newDestination = '';
      set({ extra: [...f.extra, index] });
    };
    return html`<div class="destinations-form">
      <h3>Servers by destination</h3>
      <p class="muted">
        A TestScript for several servers names them as <code>destination</code> 1, 2, … and its operations say which one gets a request. The suite maps each
        index to a server; a TestScript that names one index goes to the suite's server unless that index is mapped here, and a server chosen for the run does
        not replace a mapping.
      </p>
      ${missing.length > 0 ? html`<div class="box warn unmapped">Not mapped, though a TestScript for several servers names ${missing.length === 1 ? 'it' : 'them'}: ${missing.join(', ')}. A run reports that TestScript as an error and sends nothing.</div>` : nothing}
      ${rows.length === 0
        ? html`<p class="muted">${f.isNew ? 'Save the suite and add TestScripts first: the destinations they name are listed here.' : 'No TestScript of this suite names a destination, and none is mapped.'}</p>`
        : html`<table class="destinations-table">
            <thead><tr><th>Destination</th><th>Named by</th><th>Server</th></tr></thead>
            <tbody>
              ${rows.map(
                (r) => html`<tr data-index=${r.index}>
                  <td>${r.index}</td>
                  <td class="mono wrap">${r.files.length > 0 ? r.files.join(', ') : html`<span class="muted">no TestScript</span>`}</td>
                  <td>
                    <select aria-label=${`Server of destination ${r.index}`} class="destination-server" .value=${r.server} @change=${(e: Event) => change(r.index, val(e))}>
                      <option value="" ?selected=${r.server === ''}>not mapped</option>
                      ${this.servers.map((srv) => html`<option value=${srv.id} ?selected=${srv.id === r.server}>${srv.name}</option>`)}
                    </select>
                  </td>
                </tr>`,
              )}
            </tbody>
          </table>`}
      <p class="row">
        <label class="row">Another destination <input class="new-destination" type="number" min="1" max=${MAX_DESTINATION} .value=${this.newDestination} @input=${(e: Event) => (this.newDestination = val(e))} /></label>
        <button class="add-destination" @click=${add}>Add</button>
      </p>
    </div>`;
  }

  /** Opens the form; for a suite that exists, reads its TestScripts first so that the destinations they name are on offer. */
  private edit(suite: SuiteView | undefined): void {
    this.entries = [];
    this.newDestination = '';
    this.form = suite ? toForm(suite) : { isNew: true, name: '', path: '', fhirVersion: 'AUTO', server: '', note: '', igs: [], fhirServers: {}, extra: [] };
    if (suite?.exists) {
      const name = suite.name;
      this.api
        .listTestScripts(name)
        .then((entries) => {
          if (this.form?.name === name) this.entries = entries;
        })
        .catch(() => undefined); // the destinations are a help: a suite whose TestScripts cannot be read can still be edited
    }
  }

  private renderResolved(r: SuiteIgs) {
    return html`<section>
      <h2>IGs of ${r.suite} <span class="muted">(FHIR ${r.fhirVersion})</span></h2>
      ${r.problems.map((p) => html`<div class="box bad">${p}<div class="muted">A suite with a problem does not run.</div></div>`)}
      ${r.validatorCost ? html`<p class="muted">${r.validatorCost}</p>` : nothing}
      <table>
        <thead><tr><th>IG</th><th>Resolved</th><th>Profiles</th><th>Warnings</th></tr></thead>
        <tbody>
          ${r.igs.map(
            (ig) => html`<tr>
              <td>${ig.entry?.name ?? ig.id}</td>
              <td>${ig.check ? html`<span class=${ig.check.resolved ? 'ok' : 'bad'}>${ig.check.resolved ? `${ig.check.name ?? ig.check.kind}${ig.check.version ? `#${ig.check.version}` : ''}` : 'not resolved'}</span>` : html`<span class="bad">no such entry</span>`}</td>
              <td>${ig.check?.profileCount ?? ''}</td>
              <td>${(ig.check?.warnings ?? []).map((w) => html`<div class="warn">${w}</div>`)}</td>
            </tr>`,
          )}
        </tbody>
      </table>
    </section>`;
  }

  private async save(): Promise<void> {
    const f = this.form;
    if (!f) return;
    const suite = { name: f.name, path: f.path, fhirVersion: f.fhirVersion, igs: f.igs, server: f.server === '' ? undefined : f.server, note: f.note === '' ? undefined : f.note, fhirServers: f.fhirServers };
    try {
      if (f.isNew) await this.api.createSuite(suite);
      else await this.api.updateSuite(f.name, suite);
      this.form = undefined;
      this.failure = undefined;
      await this.load();
    } catch (e) {
      this.failure = describeError(e);
    }
  }

  private async resolve(name: string): Promise<void> {
    this.resolving = name;
    try {
      this.resolved = { ...this.resolved, [name]: await this.api.suiteIgs(name) };
      this.failure = undefined;
    } catch (e) {
      this.failure = describeError(e);
    } finally {
      this.resolving = undefined;
    }
  }

  private async deleteEntry(s: SuiteView): Promise<void> {
    if (!window.confirm(`Delete the suite ${s.name} from the workspace? Its folder is not touched.`)) return;
    try {
      await this.api.deleteSuite(s.name);
      this.failure = undefined;
      await this.load();
    } catch (e) {
      this.failure = describeError(e);
    }
  }
}
customElements.define('wb-suites', WbSuites);
