import { LitElement, html, nothing } from 'lit';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import type { BodyView, ExchangeView, HeaderView, RawExchange } from '../api/types';
import { editorLanguage, formatDuration, formatSize, prettyBody, statusClass } from '../lib/format';
import { describeError, type Failure } from '../lib/problems';
import { base } from './common';
import './editor';
import './problem';

/** An exchange: the request as it was sent and the response as it came, with the bytes on request. */
export class WbExchange extends LitElement {
  static styles = [base];
  static properties = {
    exchange: { attribute: false },
    cspNonce: { type: String },
    api: { attribute: false },
    raw: { state: true },
    failure: { state: true },
  };
  exchange: ExchangeView | undefined;
  cspNonce: string | undefined;
  api: ApiClient = api;
  raw: RawExchange | undefined;
  failure: Failure | undefined;

  protected willUpdate(changed: Map<string, unknown>): void {
    if (changed.has('exchange')) {
      this.raw = undefined;
      this.failure = undefined;
    }
  }

  render() {
    const exchange = this.exchange;
    if (!exchange) return nothing;
    const { request, response } = exchange;
    const status = statusClass(response.status);
    return html`<section>
      <h2>
        <span class="mono">${exchange.method} ${exchange.url}</span>
      </h2>
      <div class="row">
        <span class="pill ${status === 'ok' ? 'ok' : status === 'redirect' ? 'warn' : 'bad'}">${response.status} ${response.reason}</span>
        <span class="muted">${formatDuration(exchange.durationMillis)} · ${response.httpVersion} · ${exchange.id} · server ${exchange.serverId}</span>
        <button @click=${this.showRaw}>${this.raw ? 'Hide raw' : 'Show raw'}</button>
      </div>
      <wb-problem .failure=${this.failure}></wb-problem>
      ${this.raw ? this.renderRaw(this.raw) : nothing}
      <h3>Response</h3>
      ${this.headers('Response headers', response.headers)} ${this.body('The body of the response', response.body)}
      <h3>Request</h3>
      ${this.headers('Request headers (those of the server profile and the access token are in it)', request.headers)} ${this.body('The body of the request', request.body)}
    </section>`;
  }

  private headers(title: string, headers: HeaderView[]) {
    return html`<details>
      <summary>${title} (${headers.length})</summary>
      <table>
        <tbody>
          ${headers.map((h) => html`<tr><th>${h.name}</th><td class="mono wrap">${h.value}</td></tr>`)}
        </tbody>
      </table>
    </details>`;
  }

  private body(label: string, body: BodyView) {
    if (body.format === 'none') return html`<p class="muted">No body.</p>`;
    if (!body.text) return html`<p class="muted">${formatSize(body.length)} that are no text; the bytes are in the communication log.</p>`;
    return html`<wb-editor label=${label} readonly .cspNonce=${this.cspNonce} .language=${editorLanguage(body.format)} .value=${prettyBody(body.content ?? '', body.format)}></wb-editor>
      ${body.truncated ? html`<p class="muted warn">Shown cut at ${formatSize((body.content ?? '').length)} of ${formatSize(body.length)}; evaluations work on the whole body.</p>` : nothing}`;
  }

  private renderRaw(raw: RawExchange) {
    return html`<h3>Raw, as the communication log wrote it</h3>
      <pre class="mono">${raw.request}</pre>
      <pre class="mono">${raw.response || raw.error}</pre>`;
  }

  private async showRaw(): Promise<void> {
    if (this.raw) {
      this.raw = undefined;
      return;
    }
    if (!this.exchange) return;
    try {
      this.raw = await this.api.rawExchange(this.exchange.id);
      this.failure = undefined;
    } catch (e) {
      this.failure = describeError(e);
    }
  }
}
customElements.define('wb-exchange', WbExchange);
