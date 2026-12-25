import { LitElement, html, nothing } from 'lit';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import type { ExchangeView, PreviewView } from '../api/types';
import { LatestOnly, debounce } from '../lib/latest';
import { describeError, type Failure } from '../lib/problems';
import { base, val } from './common';
import './editor';
import './problem';

const EXAMPLE = `{
  "description": "the status is okay",
  "response": "okay",
  "warningOnly": false
}`;

/**
 * An assertion as it is written in a TestScript (<code>test.action.assert</code>), and what the runner would decide about it
 * on the response – by the engine's own evaluation, not a copy (ADR-0034). Tried here, it can be pasted into the TestScript.
 */
export class WbAssertion extends LitElement {
  static styles = [base];
  static properties = {
    exchange: { attribute: false },
    api: { attribute: false },
    cspNonce: { type: String },
    text: { state: true },
    version: { state: true },
    verdict: { state: true },
    failure: { state: true },
    invalid: { state: true },
  };
  exchange: ExchangeView | undefined;
  api: ApiClient = api;
  cspNonce: string | undefined;
  text = EXAMPLE;
  version = '';
  verdict: PreviewView | undefined;
  failure: Failure | undefined;
  invalid: string | undefined;

  private readonly latest = new LatestOnly();
  private readonly schedule = debounce(() => void this.preview(), 400);

  protected willUpdate(changed: Map<string, unknown>): void {
    if (changed.has('exchange')) {
      this.verdict = undefined;
      this.schedule();
    }
  }

  disconnectedCallback(): void {
    super.disconnectedCallback();
    this.schedule.cancel();
    this.latest.cancel();
  }

  render() {
    return html`<section>
      <h2>Preview an assertion</h2>
      <p class="muted">
        An assertion as <code>TestScript.test.action.assert</code> reads in the version. Variables (<code>\${name}</code>) are values of a run, so
        a preview cannot resolve them.
      </p>
      <div class="row">
        <select aria-label="FHIR version of the assertion" .value=${this.version} @change=${(e: Event) => this.setVersion(val(e))}>
          <option value="">version of the server</option>
          <option value="R4">R4</option>
          <option value="R5">R5</option>
        </select>
      </div>
      <wb-editor label="The assertion as JSON" .cspNonce=${this.cspNonce} language="json" .value=${this.text} @editor-change=${(e: CustomEvent<string>) => this.setText(e.detail)}></wb-editor>
      ${this.invalid ? html`<p class="warn">${this.invalid}</p>` : nothing}
      <wb-problem .failure=${this.failure}></wb-problem>
      ${this.verdict ? this.renderVerdict(this.verdict) : nothing}
    </section>`;
  }

  private renderVerdict(verdict: PreviewView) {
    const tone = verdict.outcome === 'pass' ? 'ok' : verdict.outcome === 'fail' ? 'bad' : 'warn';
    return html`<div class="box ${tone}">
      <span class="pill ${tone}">${verdict.outcome}${verdict.warning ? ' with a warning' : ''}</span>
      <span class="mono">${verdict.description}</span>
      ${verdict.message ? html`<p>${verdict.message}</p>` : nothing}
      ${verdict.notes.map((note) => html`<p class="muted">${note}</p>`)}
      <div class="muted">Decided on ${verdict.requestId ?? 'the exchange'} by the FHIR ${verdict.version} reader and engine</div>
    </div>`;
  }

  private setText(text: string): void {
    this.text = text;
    this.schedule();
  }

  private setVersion(version: string): void {
    this.version = version;
    this.schedule();
  }

  private async preview(): Promise<void> {
    const exchange = this.exchange;
    if (!exchange) return;
    let assertion: unknown;
    try {
      assertion = JSON.parse(this.text);
    } catch {
      this.invalid = 'Not valid JSON yet.';
      this.verdict = undefined;
      return;
    }
    if (typeof assertion !== 'object' || assertion === null || Array.isArray(assertion)) {
      this.invalid = 'An assertion is a JSON object.';
      this.verdict = undefined;
      return;
    }
    this.invalid = undefined;
    try {
      const verdict = await this.latest.run(() =>
        this.api.previewAssertion({
          exchangeId: exchange.id,
          assertion: assertion as Record<string, never>,
          version: this.version === '' ? undefined : this.version,
        }),
      );
      if (verdict) {
        this.verdict = verdict;
        this.failure = undefined;
      }
    } catch (e) {
      this.verdict = undefined;
      this.failure = describeError(e);
    }
  }
}
customElements.define('wb-assertion', WbAssertion);
