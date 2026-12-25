import { LitElement, html, nothing } from 'lit';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import type { EvaluationRequest, EvaluationView, ExchangeView } from '../api/types';
import { LatestOnly, debounce } from '../lib/latest';
import { describeError, type Failure } from '../lib/problems';
import { base, val } from './common';
import './problem';

type Kind = EvaluationRequest['kind'];

/**
 * An expression or path on the response, evaluated as you type by the runner's own engine – what an assertion or a variable
 * of a TestScript would make of it (ADR-0028). A reason it cannot be evaluated is the result; notes say what is known to
 * surprise in this version.
 */
export class WbEvaluation extends LitElement {
  static styles = [base];
  static properties = {
    exchange: { attribute: false },
    api: { attribute: false },
    kind: { state: true },
    expression: { state: true },
    target: { state: true },
    version: { state: true },
    result: { state: true },
    failure: { state: true },
    busy: { state: true },
  };
  exchange: ExchangeView | undefined;
  api: ApiClient = api;
  kind: Kind = 'fhirpath';
  expression = '';
  target: 'response' | 'request' = 'response';
  version = '';
  result: EvaluationView | undefined;
  failure: Failure | undefined;
  busy = false;

  private readonly latest = new LatestOnly();
  private readonly schedule = debounce(() => void this.evaluate(), 250);

  protected willUpdate(changed: Map<string, unknown>): void {
    if (changed.has('exchange')) {
      this.result = undefined;
      this.schedule();
    }
  }

  disconnectedCallback(): void {
    super.disconnectedCallback();
    this.schedule.cancel();
    this.latest.cancel();
  }

  render() {
    const placeholder =
      this.kind === 'fhirpath' ? 'Patient.name.family' : this.kind === 'jsonpath' ? '$.name[0].family' : 'Patient/name/family/@value';
    return html`<section>
      <h2>Evaluate</h2>
      <div class="row">
        <select aria-label="Kind of expression" .value=${this.kind} @change=${(e: Event) => this.change({ kind: val(e) as Kind })}>
          <option value="fhirpath">FHIRPath</option>
          <option value="jsonpath">JSONPath</option>
          <option value="xpath">XPath</option>
        </select>
        <select aria-label="Evaluate on" .value=${this.target} @change=${(e: Event) => this.change({ target: val(e) as 'response' | 'request' })}>
          <option value="response">on the response</option>
          <option value="request">on the request</option>
        </select>
        <select .value=${this.version} @change=${(e: Event) => this.change({ version: val(e) })} title="The FHIR version of the engine">
          <option value="">version of the server</option>
          <option value="R4">R4</option>
          <option value="R5">R5</option>
        </select>
        <input aria-label="Expression" class="grow mono" .value=${this.expression} placeholder=${placeholder} @input=${(e: Event) => this.change({ expression: val(e) })} />
        ${this.busy ? html`<span class="muted">evaluating…</span>` : nothing}
      </div>
      <wb-problem .failure=${this.failure}></wb-problem>
      ${this.result ? this.renderResult(this.result) : html`<p class="muted">Type an expression: it is evaluated on the body as you type.</p>`}
    </section>`;
  }

  private renderResult(result: EvaluationView) {
    return html`${result.error ? html`<div class="box bad" role="alert">${result.error}</div>` : nothing}
      ${!result.error && result.totalCount === 0
        ? html`<p>It found nothing – an <code>empty</code> assertion passes, any other fails. <span class="muted">(${result.version} engine)</span></p>`
        : nothing}
      ${result.values.length > 0
        ? html`<table>
              <thead><tr><th>Type</th><th>Value (${result.totalCount} found${result.truncated ? ', cut' : ''}, ${result.version} engine)</th></tr></thead>
              <tbody>
                ${result.values.map((v) => html`<tr><td><span class="pill">${v.type}</span></td><td class="mono wrap">${v.text}</td></tr>`)}
              </tbody>
            </table>`
        : nothing}
      ${result.notes.map(
        (note) => html`<div class="box warn"><strong>Good to know.</strong> ${note.text}<div class="muted">Pinned by ${note.pinnedBy}</div></div>`,
      )}`;
  }

  private change(change: { kind?: Kind; target?: 'response' | 'request'; version?: string; expression?: string }): void {
    Object.assign(this, change);
    this.schedule();
  }

  private async evaluate(): Promise<void> {
    const exchange = this.exchange;
    if (!exchange || this.expression.trim() === '') {
      this.result = undefined;
      this.failure = undefined;
      this.busy = false;
      return;
    }
    this.busy = true;
    try {
      const result = await this.latest.run(() =>
        this.api.evaluate({
          exchangeId: exchange.id,
          target: this.target,
          kind: this.kind,
          expression: this.expression,
          version: this.version === '' ? undefined : this.version,
        }),
      );
      if (result) {
        this.result = result;
        this.failure = undefined;
        this.busy = false;
      }
    } catch (e) {
      this.failure = describeError(e);
      this.busy = false;
    }
  }
}
customElements.define('wb-evaluation', WbEvaluation);
