import { LitElement, html, nothing } from 'lit';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import type { IgEntry, ServerProfile, SuiteIgs, SuiteView } from '../api/types';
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
}

function toForm(s: SuiteView): SuiteForm {
  return { isNew: false, name: s.name, path: s.path, fhirVersion: s.fhirVersion, server: s.server ?? '', note: s.note ?? '', igs: [...s.igs] };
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
    failure: { state: true },
  };
  api: ApiClient = api;
  suites: SuiteView[] = [];
  igs: IgEntry[] = [];
  servers: ServerProfile[] = [];
  form: SuiteForm | undefined;
  resolved: Record<string, SuiteIgs> = {};
  resolving: string | undefined;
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
                    <td>${s.server ?? html`<span class="muted">not set</span>`}</td>
                    <td class="row">
                      <button ?disabled=${this.resolving === s.name} @click=${() => this.resolve(s.name)}>${this.resolving === s.name ? 'Resolving…' : 'Resolve IGs'}</button>
                      <button @click=${() => (this.form = toForm(s))}>Edit</button>
                      <button class="danger" @click=${() => this.deleteEntry(s)}>Delete</button>
                    </td>
                  </tr>`,
                )}
              </tbody>
            </table>`}
        <p><button class="primary" @click=${() => (this.form = { isNew: true, name: '', path: '', fhirVersion: 'AUTO', server: '', note: '', igs: [] })}>New suite</button></p>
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
      ${f.isNew ? html`<label>Name (the name of the folder if empty)</label><input class="wide mono" .value=${f.name} @input=${(e: Event) => set({ name: val(e) })} />` : nothing}
      <label>Folder – relative to the workspace, or absolute</label>
      <input class="wide mono" .value=${f.path} @input=${(e: Event) => set({ path: val(e) })} />
      <label>FHIR version</label>
      <select .value=${f.fhirVersion} @change=${(e: Event) => set({ fhirVersion: val(e) })}>
        ${['AUTO', 'R4', 'R5'].map((v) => html`<option ?selected=${v === f.fhirVersion}>${v}</option>`)}
      </select>
      <label>Server it runs against</label>
      <select .value=${f.server} @change=${(e: Event) => set({ server: val(e) })}>
        <option value="">not set</option>
        ${this.servers.map((s) => html`<option value=${s.id} ?selected=${s.id === f.server}>${s.name}</option>`)}
      </select>
      <label>Note</label><input class="wide" .value=${f.note} @input=${(e: Event) => set({ note: val(e) })} />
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
      <p class="row"><button class="primary" @click=${this.save}>Save</button><button @click=${() => (this.form = undefined)}>Cancel</button></p>
    </form>`;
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
    const suite = { name: f.name, path: f.path, fhirVersion: f.fhirVersion, igs: f.igs, server: f.server === '' ? undefined : f.server, note: f.note === '' ? undefined : f.note };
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
