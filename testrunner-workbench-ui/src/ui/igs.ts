import { LitElement, html, nothing } from 'lit';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import type { IgCheck, IgEntry, IgProfileView } from '../api/types';
import { describeError, type Failure } from '../lib/problems';
import { base, val } from './common';
import './problem';

interface IgForm {
  isNew: boolean;
  id: string;
  name: string;
  kind: 'package' | 'path';
  source: string;
  fhirVersion: string;
  note: string;
}

function toForm(e: IgEntry): IgForm {
  return {
    isNew: false,
    id: e.id,
    name: e.name,
    kind: e.source.package !== undefined ? 'package' : 'path',
    source: e.source.package ?? e.source.path ?? '',
    fhirVersion: e.fhirVersion ?? '',
    note: e.note ?? '',
  };
}

function toEntry(f: IgForm): IgEntry {
  return {
    id: f.id,
    name: f.name,
    source: f.kind === 'package' ? { package: f.source } : { path: f.source },
    fhirVersion: f.fhirVersion === '' ? undefined : f.fhirVersion,
    note: f.note === '' ? undefined : f.note,
  };
}

/**
 * The IGs a person adds to test against (ADR-0036): a package, a folder or a file. Nothing is built in; AT Core is one IG like
 * another. <em>Check</em> resolves an entry exactly as a run would – which downloads a package that is not in the cache.
 */
export class WbIgs extends LitElement {
  static styles = [base];
  static properties = {
    api: { attribute: false },
    igs: { state: true },
    form: { state: true },
    checks: { state: true },
    profiles: { state: true },
    checking: { state: true },
    filter: { state: true },
    failure: { state: true },
  };
  api: ApiClient = api;
  igs: IgEntry[] = [];
  form: IgForm | undefined;
  checks: Record<string, IgCheck> = {};
  profiles: Record<string, IgProfileView[]> = {};
  checking: string | undefined;
  filter = '';
  failure: Failure | undefined;

  connectedCallback(): void {
    super.connectedCallback();
    void this.load();
  }

  private async load(): Promise<void> {
    try {
      this.igs = await this.api.listIgs();
    } catch (e) {
      this.failure = describeError(e);
    }
  }

  render() {
    return html`<section>
        <h2>Implementation guides</h2>
        <wb-problem .failure=${this.failure}></wb-problem>
        ${this.igs.length === 0
          ? html`<p class="muted">No IG yet. Add the package, folder or file you want to test against, then bind it to a suite.</p>`
          : html`<table>
              <thead><tr><th>Name</th><th>Source</th><th>FHIR</th><th></th></tr></thead>
              <tbody>
                ${this.igs.map(
                  (e) => html`<tr>
                    <td>${e.name}<div class="muted mono">${e.id}</div></td>
                    <td class="mono wrap">${e.source.package ?? e.source.path} <span class="muted">${e.source.package ? '(package)' : '(local copy)'}</span></td>
                    <td>${e.fhirVersion ?? html`<span class="muted">from the IG</span>`}</td>
                    <td>
                      <div class="row">
                        <button ?disabled=${this.checking === e.id} @click=${() => this.check(e.id)}>${this.checking === e.id ? 'Resolving…' : 'Check'}</button>
                        <button @click=${() => (this.form = toForm(e))}>Edit</button>
                        <button class="danger" @click=${() => this.deleteEntry(e)}>Delete</button>
                      </div>
                    </td>
                  </tr>`,
                )}
              </tbody>
            </table>`}
        <p><button class="primary" @click=${() => (this.form = { isNew: true, id: '', name: '', kind: 'package', source: '', fhirVersion: '', note: '' })}>New IG</button></p>
      </section>
      ${this.form ? this.renderForm(this.form) : nothing} ${Object.entries(this.checks).map(([id, check]) => this.renderCheck(id, check))}`;
  }

  private renderForm(f: IgForm) {
    const set = (change: Partial<IgForm>): void => {
      this.form = { ...f, ...change };
    };
    return html`<form @submit=${(e: Event) => e.preventDefault()}>
      <h2>${f.isNew ? 'New IG' : `IG ${f.id}`}</h2>
      <label for="name">Name</label><input id="name" class="wide" .value=${f.name} @input=${(e: Event) => set({ name: val(e) })} />
      ${f.isNew ? html`<label for="id">Id (made from the name if empty)</label><input id="id" class="wide mono" .value=${f.id} @input=${(e: Event) => set({ id: val(e) })} />` : nothing}
      <label for="kind">Where it comes from</label>
      <select id="kind" .value=${f.kind} @change=${(e: Event) => set({ kind: val(e) as 'package' | 'path' })}>
        <option value="package" ?selected=${f.kind === 'package'}>A package of the registry</option>
        <option value="path" ?selected=${f.kind === 'path'}>A folder or file (a local copy)</option>
      </select>
      <label for="source">${f.kind === 'package' ? 'Package and version: name#version, e.g. example.ig#2.1.0, #2.1.x, #current, #dev' : 'Path – relative to the workspace, or absolute (read only)'}</label>
      <input id="source" class="wide mono" .value=${f.source} @input=${(e: Event) => set({ source: val(e) })} />
      <label for="fhir-version">FHIR version (a package says it itself; declare it for a folder or file)</label>
      <select id="fhir-version" .value=${f.fhirVersion} @change=${(e: Event) => set({ fhirVersion: val(e) })}>
        <option value="">not set</option><option ?selected=${f.fhirVersion === 'R4'}>R4</option><option ?selected=${f.fhirVersion === 'R5'}>R5</option>
      </select>
      <label for="note">Note</label><input id="note" class="wide" .value=${f.note} @input=${(e: Event) => set({ note: val(e) })} />
      <p class="row">
        <button class="primary" @click=${this.save}>Save</button><button @click=${() => (this.form = undefined)}>Cancel</button>
      </p>
    </form>`;
  }

  private renderCheck(id: string, c: IgCheck) {
    const profiles = (this.profiles[id] ?? []).filter((p) => (p.url + (p.name ?? '') + (p.type ?? '')).toLowerCase().includes(this.filter.toLowerCase()));
    return html`<section>
      <h2>Check of ${id}</h2>
      <p>
        <span class="pill ${c.resolved ? 'ok' : 'bad'}">${c.resolved ? 'resolved' : 'not resolved'}</span>
        ${c.kind === 'package'
          ? html`${c.name}#${c.version ?? '?'} <span class="muted">(asked for ${c.requestedVersion}) · from the ${c.origin} · checksum ${c.checksum}${c.date ? ` · built ${c.date}` : ''}</span>`
          : html`<span class="muted">${c.kind} – a local copy, no version</span>`}
        · FHIR ${c.fhirVersions.join(', ') || 'unknown'} · ${c.profileCount} profiles ${c.usedBy.length > 0 ? html`· used by ${c.usedBy.join(', ')}` : nothing}
      </p>
      ${c.problems.map((p) => html`<div class="box bad">${p}</div>`)} ${c.warnings.map((w) => html`<div class="box warn">${w}</div>`)}
      ${c.notIndexed.length > 0 ? html`<div class="box warn"><strong>Not indexed:</strong><ul class="plain">${c.notIndexed.map((n) => html`<li>${n}</li>`)}</ul></div>` : nothing}
      ${c.dependencies.length > 0
        ? html`<details><summary>${c.dependencies.length} dependencies</summary>
            <table><thead><tr><th>Package</th><th>Needed by</th><th>Status</th><th>Origin</th></tr></thead><tbody>
              ${c.dependencies.map((d) => html`<tr><td class="mono">${d.name}#${d.version}</td><td class="mono">${d.requiredBy}</td><td class=${d.status === 'unresolvable' ? 'bad' : ''}>${d.status}${d.problem ? html`<div class="muted">${d.problem}</div>` : nothing}</td><td>${d.origin ?? ''} ${d.checksum ?? ''}</td></tr>`)}
            </tbody></table></details>`
        : nothing}
      <h3>Profiles</h3>
      <input aria-label="Filter the profiles" class="wide" placeholder="Filter by URL, name or type" .value=${this.filter} @input=${(e: Event) => (this.filter = val(e))} />
      <table>
        <thead><tr><th>Canonical URL</th><th>Name</th><th>Type</th><th>Kind</th><th>Derivation</th></tr></thead>
        <tbody>${profiles.map((p) => html`<tr><td class="mono wrap">${p.url}</td><td>${p.name ?? ''}</td><td>${p.type ?? ''}</td><td>${p.kind ?? ''}</td><td>${p.derivation ?? ''}</td></tr>`)}</tbody>
      </table>
    </section>`;
  }

  private async save(): Promise<void> {
    const f = this.form;
    if (!f) return;
    try {
      if (f.isNew) await this.api.createIg(toEntry(f));
      else await this.api.updateIg(f.id, toEntry(f));
      this.form = undefined;
      this.failure = undefined;
      await this.load();
    } catch (e) {
      this.failure = describeError(e);
    }
  }

  private async check(id: string): Promise<void> {
    this.checking = id;
    try {
      const [check, profiles] = await Promise.all([this.api.checkIg(id), this.api.listIgProfiles(id)]);
      this.checks = { ...this.checks, [id]: check };
      this.profiles = { ...this.profiles, [id]: profiles };
      this.failure = undefined;
    } catch (e) {
      this.failure = describeError(e);
    } finally {
      this.checking = undefined;
    }
  }

  private async deleteEntry(entry: IgEntry): Promise<void> {
    if (!window.confirm(`Delete the IG ${entry.name}?`)) return;
    try {
      await this.api.deleteIg(entry.id);
      this.failure = undefined;
      await this.load();
    } catch (e) {
      this.failure = describeError(e);
    }
  }
}
customElements.define('wb-igs', WbIgs);
