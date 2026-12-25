import { LitElement, html, nothing } from 'lit';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import type { Info, ServerCheck, ServerProfile } from '../api/types';
import { mapToRows, rowsToMap, type HeaderRow } from '../lib/headers';
import { describeError, type Failure } from '../lib/problems';
import { base, checked, val } from './common';
import './header-rows';
import './problem';

interface ServerForm {
  isNew: boolean;
  id: string;
  name: string;
  baseUrl: string;
  fhirVersion: string;
  note: string;
  headers: HeaderRow[];
  oauth: boolean;
  tokenUrl: string;
  clientId: string;
  clientSecret: string;
  scope: string;
  clientAuthentication: 'BASIC' | 'POST';
}

function emptyForm(): ServerForm {
  return {
    isNew: true,
    id: '',
    name: '',
    baseUrl: 'http://localhost:8080/fhir',
    fhirVersion: '',
    note: '',
    headers: mapToRows(undefined),
    oauth: false,
    tokenUrl: '',
    clientId: '',
    clientSecret: '',
    scope: '',
    clientAuthentication: 'BASIC',
  };
}

function toForm(p: ServerProfile): ServerForm {
  return {
    isNew: false,
    id: p.id,
    name: p.name,
    baseUrl: p.baseUrl,
    fhirVersion: p.fhirVersion ?? '',
    note: p.note ?? '',
    headers: mapToRows(p.headers),
    oauth: p.oauth2 !== undefined,
    tokenUrl: p.oauth2?.tokenUrl ?? '',
    clientId: p.oauth2?.clientId ?? '',
    clientSecret: p.oauth2?.clientSecret ?? '',
    scope: p.oauth2?.scope ?? '',
    clientAuthentication: p.oauth2?.clientAuthentication ?? 'BASIC',
  };
}

function toProfile(f: ServerForm): ServerProfile {
  return {
    id: f.id,
    name: f.name,
    baseUrl: f.baseUrl,
    headers: rowsToMap(f.headers),
    oauth2: f.oauth
      ? { tokenUrl: f.tokenUrl, clientId: f.clientId, clientSecret: f.clientSecret, scope: f.scope === '' ? undefined : f.scope, clientAuthentication: f.clientAuthentication }
      : undefined,
    fhirVersion: f.fhirVersion === '' ? undefined : f.fhirVersion,
    note: f.note === '' ? undefined : f.note,
  };
}

/** The servers to explore and test against (ADR-0032). Credentials are references to environment variables, never values. */
export class WbServers extends LitElement {
  static styles = [base];
  static properties = {
    api: { attribute: false },
    info: { attribute: false },
    servers: { state: true },
    form: { state: true },
    checks: { state: true },
    checking: { state: true },
    failure: { state: true },
  };
  api: ApiClient = api;
  info: Info | undefined;
  servers: ServerProfile[] = [];
  form: ServerForm | undefined;
  checks: Record<string, ServerCheck> = {};
  checking: string | undefined;
  failure: Failure | undefined;

  connectedCallback(): void {
    super.connectedCallback();
    void this.load();
  }

  private async load(): Promise<void> {
    try {
      this.servers = await this.api.listServers();
    } catch (e) {
      this.failure = describeError(e);
    }
  }

  render() {
    return html`<section>
        <h2>Servers</h2>
        <wb-problem .failure=${this.failure}></wb-problem>
        ${this.servers.length === 0
          ? html`<p class="muted">No server yet. A server profile has a base URL, a FHIR version and credentials – as references to environment variables.</p>`
          : html`<table>
              <thead><tr><th>Name</th><th>Base URL</th><th>FHIR</th><th>Last check</th><th></th></tr></thead>
              <tbody>
                ${this.servers.map((s) => this.row(s))}
              </tbody>
            </table>`}
        <p><button class="primary" @click=${() => (this.form = emptyForm())}>New server</button></p>
      </section>
      ${this.form ? this.renderForm(this.form) : nothing}
      ${Object.entries(this.checks).map(([id, check]) => this.renderCheck(id, check))}`;
  }

  private row(s: ServerProfile) {
    const last = s.lastCheck;
    return html`<tr>
      <td>${s.name}<div class="muted mono">${s.id}</div></td>
      <td class="mono wrap">${s.baseUrl}</td>
      <td>${s.fhirVersion ?? html`<span class="muted">unknown</span>`}</td>
      <td>
        ${last ? html`<span class=${last.reachable ? 'ok' : 'bad'}>${last.reachable ? 'answered' : 'no answer'}</span><div class="muted">${last.message}</div>` : html`<span class="muted">never</span>`}
      </td>
      <td>
        <div class="row">
          <button ?disabled=${this.checking === s.id} @click=${() => this.check(s.id)}>${this.checking === s.id ? 'Checking…' : 'Check'}</button>
          <button @click=${() => (this.form = toForm(s))}>Edit</button>
          <button class="danger" @click=${() => this.deleteEntry(s)}>Delete</button>
        </div>
      </td>
    </tr>`;
  }

  private renderForm(f: ServerForm) {
    const set = (change: Partial<ServerForm>): void => {
      this.form = { ...f, ...change };
    };
    return html`<form @submit=${(e: Event) => e.preventDefault()}>
      <h2>${f.isNew ? 'New server' : `Server ${f.id}`}</h2>
      <label for="name">Name</label>
      <input id="name" class="wide" .value=${f.name} @input=${(e: Event) => set({ name: val(e) })} />
      ${f.isNew ? html`<label for="id">Id (made from the name if empty)</label><input id="id" class="wide mono" .value=${f.id} @input=${(e: Event) => set({ id: val(e) })} />` : nothing}
      <label for="base-url">Base URL – the explorer sends only to this, by a path below it</label>
      <input id="base-url" class="wide mono" .value=${f.baseUrl} @input=${(e: Event) => set({ baseUrl: val(e) })} />
      <label for="fhir-version">FHIR version (Check finds it if empty)</label>
      <select id="fhir-version" .value=${f.fhirVersion} @change=${(e: Event) => set({ fhirVersion: val(e) })}>
        <option value="">not set</option>
        ${(this.info?.fhirVersions ?? ['R4', 'R5']).map((v) => html`<option ?selected=${v === f.fhirVersion}>${v}</option>`)}
      </select>
      <label for="note">Note</label>
      <input id="note" class="wide" .value=${f.note} @input=${(e: Event) => set({ note: val(e) })} />
      <h3>Headers</h3>
      <p class="muted">
        A header that carries credentials (${(this.info?.redactHeaders ?? []).join(', ')}) is a reference to an environment variable, e.g.
        <code>Bearer \${FHIR_TOKEN}</code> – nothing secret is written to the workspace.
      </p>
      <wb-header-rows .rows=${f.headers} valuePlaceholder="value or Bearer \${FHIR_TOKEN}" @rows-change=${(e: CustomEvent<HeaderRow[]>) => set({ headers: e.detail })}></wb-header-rows>
      <h3><label><input type="checkbox" .checked=${f.oauth} @change=${(e: Event) => set({ oauth: checked(e) })} /> OAuth2 client credentials</label></h3>
      ${f.oauth
        ? html`<label for="token-url">Token URL</label><input id="token-url" class="wide mono" .value=${f.tokenUrl} @input=${(e: Event) => set({ tokenUrl: val(e) })} />
            <label for="client-id">Client id</label><input id="client-id" class="wide mono" .value=${f.clientId} @input=${(e: Event) => set({ clientId: val(e) })} />
            <label for="client-secret">Client secret – a reference</label>
            <input id="client-secret" class="wide mono" placeholder="\${FHIR_CLIENT_SECRET}" .value=${f.clientSecret} @input=${(e: Event) => set({ clientSecret: val(e) })} />
            <label for="scope">Scope</label><input id="scope" class="wide mono" .value=${f.scope} @input=${(e: Event) => set({ scope: val(e) })} />
            <label for="client-authentication">Client authentication</label>
            <select id="client-authentication" .value=${f.clientAuthentication} @change=${(e: Event) => set({ clientAuthentication: val(e) as 'BASIC' | 'POST' })}>
              <option>BASIC</option><option>POST</option>
            </select>`
        : nothing}
      <p class="row">
        <button class="primary" @click=${this.save}>Save</button>
        <button @click=${() => (this.form = undefined)}>Cancel</button>
      </p>
    </form>`;
  }

  private renderCheck(id: string, c: ServerCheck) {
    return html`<section>
      <h2>Check of ${id} <span class="muted">${c.checkedAt} · ${c.exchangeId}</span></h2>
      <p>
        <span class="pill ${c.status === 200 ? 'ok' : 'bad'}">${c.status}</span>
        FHIR ${c.fhirVersion ?? html`<span class="warn">${c.reportedFhirVersion ?? 'unknown'}</span>`} ${c.software ? html`· ${c.software}` : nothing}
      </p>
      ${c.problems.map((p) => html`<div class="box bad">${p}</div>`)} ${c.warnings.map((w) => html`<div class="box warn">${w}</div>`)}
      ${c.resourceTypes.length > 0 ? html`<p><strong>${c.resourceTypes.length} resource types:</strong> <span class="mono">${c.resourceTypes.join(', ')}</span></p>` : nothing}
      <details>
        <summary>${c.declaredProfiles.length} profiles and ${c.implementationGuides.length} implementation guides it declares</summary>
        <ul class="plain mono">
          ${[...c.implementationGuides, ...c.declaredProfiles].map((p) => html`<li>${p}</li>`)}
        </ul>
      </details>
      ${c.suites.map(
        (s) => html`<h3>Suite ${s.suite} <span class="muted">(FHIR ${s.fhirVersion}, IGs ${s.igs.join(', ')}) – information, never a block</span></h3>
          ${s.problems.map((p) => html`<div class="box warn">${p}</div>`)}
          <details><summary>${s.declaredNoIg.length} declared, no IG of the suite defines them</summary><ul class="plain mono">${s.declaredNoIg.map((u) => html`<li>${u}</li>`)}</ul></details>
          <details><summary>${s.igNotDeclared.length} defined by an IG of the suite, not declared</summary><ul class="plain mono">${s.igNotDeclared.map((u) => html`<li>${u}</li>`)}</ul></details>`,
      )}
    </section>`;
  }

  private async save(): Promise<void> {
    const f = this.form;
    if (!f) return;
    try {
      if (f.isNew) await this.api.createServer(toProfile(f));
      else await this.api.updateServer(f.id, toProfile(f));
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
      this.checks = { ...this.checks, [id]: await this.api.checkServer(id) };
      this.failure = undefined;
    } catch (e) {
      this.failure = describeError(e);
    } finally {
      this.checking = undefined;
      await this.load();
    }
  }

  private async deleteEntry(s: ServerProfile): Promise<void> {
    if (!window.confirm(`Delete the server ${s.name}?`)) return;
    try {
      await this.api.deleteServer(s.id);
      this.failure = undefined;
      await this.load();
    } catch (e) {
      this.failure = describeError(e);
    }
  }
}
customElements.define('wb-servers', WbServers);
