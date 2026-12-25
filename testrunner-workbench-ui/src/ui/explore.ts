import { LitElement, html, nothing } from 'lit';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import type { ExchangeView, ServerProfile } from '../api/types';
import { mapToRows, rowsToMap, type HeaderRow } from '../lib/headers';
import { describeError, type Failure } from '../lib/problems';
import { base, val } from './common';
import './assertion';
import './editor';
import './evaluation';
import './exchange';
import './exchange-validate';
import './header-rows';
import './problem';
import './suggestions';

const METHODS = ['GET', 'POST', 'PUT', 'PATCH', 'DELETE', 'HEAD', 'OPTIONS'] as const;

/** Send a request to a configured server and look at what comes back (ADR-0028, job 1: Explore). */
export class WbExplore extends LitElement {
  static styles = [base];
  static properties = {
    api: { attribute: false },
    cspNonce: { type: String },
    servers: { state: true },
    serverId: { state: true },
    method: { state: true },
    path: { state: true },
    headers: { state: true },
    body: { state: true },
    exchange: { state: true },
    failure: { state: true },
    sending: { state: true },
  };
  api: ApiClient = api;
  cspNonce: string | undefined;
  servers: ServerProfile[] = [];
  serverId = '';
  method: (typeof METHODS)[number] = 'GET';
  path = 'metadata';
  headers: HeaderRow[] = mapToRows(undefined);
  body = '';
  exchange: ExchangeView | undefined;
  failure: Failure | undefined;
  sending = false;

  connectedCallback(): void {
    super.connectedCallback();
    void this.load();
  }

  private async load(): Promise<void> {
    try {
      this.servers = await this.api.listServers();
      if (this.serverId === '' && this.servers[0]) this.serverId = this.servers[0].id;
    } catch (e) {
      this.failure = describeError(e);
    }
  }

  render() {
    const hasBody = this.method === 'POST' || this.method === 'PUT' || this.method === 'PATCH';
    if (this.servers.length === 0 && !this.failure) {
      return html`<section><h2>Explore</h2><p>There is no server yet. <a href="#/servers">Add one</a> to send a request to it.</p></section>`;
    }
    return html`<section>
        <h2>Request</h2>
        <div class="row">
          <select .value=${this.serverId} @change=${(e: Event) => (this.serverId = val(e))} title="The server it is sent to">
            ${this.servers.map((s) => html`<option value=${s.id} ?selected=${s.id === this.serverId}>${s.name}</option>`)}
          </select>
          <select aria-label="HTTP method" .value=${this.method} @change=${(e: Event) => (this.method = val(e) as (typeof METHODS)[number])}>
            ${METHODS.map((m) => html`<option ?selected=${m === this.method}>${m}</option>`)}
          </select>
          <input aria-label="Path below the base of the server"
            class="grow mono"
            .value=${this.path}
            placeholder="Patient?name=Muster – a path below the base of the server"
            @input=${(e: Event) => (this.path = val(e))}
            @keydown=${(e: KeyboardEvent) => e.key === 'Enter' && void this.send()}
          />
          <button class="primary" ?disabled=${this.sending || this.serverId === ''} @click=${this.send}>Send</button>
        </div>
        <details>
          <summary>Headers (the server profile's are added; yours replace those of the same name)</summary>
          <wb-header-rows .rows=${this.headers} @rows-change=${(e: CustomEvent<HeaderRow[]>) => (this.headers = e.detail)}></wb-header-rows>
        </details>
        ${hasBody
          ? html`<h3>Body</h3>
              <wb-editor label="Body of the request" .cspNonce=${this.cspNonce} language="json" .value=${this.body} @editor-change=${(e: CustomEvent<string>) => (this.body = e.detail)}></wb-editor>`
          : nothing}
        <wb-problem .failure=${this.failure}></wb-problem>
      </section>
      ${this.exchange
        ? html`<wb-exchange .exchange=${this.exchange} .cspNonce=${this.cspNonce} .api=${this.api}></wb-exchange>
            <wb-evaluation .exchange=${this.exchange} .api=${this.api}></wb-evaluation>
            <wb-assertion .exchange=${this.exchange} .api=${this.api} .cspNonce=${this.cspNonce}></wb-assertion>
            <wb-exchange-validate .exchange=${this.exchange} .api=${this.api}></wb-exchange-validate>
            <wb-suggestions .exchange=${this.exchange} .api=${this.api}></wb-suggestions>`
        : nothing}`;
  }

  private async send(): Promise<void> {
    this.sending = true;
    this.failure = undefined;
    try {
      this.exchange = await this.api.sendRequest({
        serverId: this.serverId,
        method: this.method,
        path: this.path,
        headers: rowsToMap(this.headers),
        body: this.body === '' ? undefined : this.body,
      });
    } catch (e) {
      this.failure = describeError(e);
    } finally {
      this.sending = false;
    }
  }
}
customElements.define('wb-explore', WbExplore);
