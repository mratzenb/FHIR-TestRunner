import { LitElement, html, nothing, type PropertyValues } from 'lit';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import type { ExchangeView, IgProfileView, SuiteView, ValidationView } from '../api/types';
import { describeError, type Failure } from '../lib/problems';
import { base, val } from './common';
import './problem';
import './validation';

/**
 * Validates the body of the exchange that is shown – the response or the request – against the base specification, or against
 * a profile of the IGs of a suite: the same port and request a run builds, so this is what `validateProfileId` would say
 * (ADR-0035). A validation that could not be done is "not validated", never valid.
 */
export class WbExchangeValidate extends LitElement {
  static styles = [base];
  static properties = {
    exchange: { attribute: false },
    api: { attribute: false },
    suites: { state: true },
    target: { state: true },
    suiteName: { state: true },
    profiles: { state: true },
    profile: { state: true },
    result: { state: true },
    busy: { state: true },
    failure: { state: true },
  };
  exchange: ExchangeView | undefined;
  api: ApiClient = api;
  suites: SuiteView[] = [];
  target: 'response' | 'request' = 'response';
  suiteName = '';
  profiles: IgProfileView[] = [];
  profile = '';
  result: ValidationView | undefined;
  busy = false;
  failure: Failure | undefined;

  connectedCallback(): void {
    super.connectedCallback();
    void this.loadSuites();
  }

  private async loadSuites(): Promise<void> {
    try {
      this.suites = await this.api.listSuites();
    } catch (e) {
      this.failure = describeError(e);
    }
  }

  protected willUpdate(changed: PropertyValues): void {
    if (changed.has('exchange')) {
      this.result = undefined;
      this.failure = undefined;
      if (this.exchange?.request.body.format === 'none') this.target = 'response';
    }
  }

  render() {
    const exchange = this.exchange;
    if (!exchange) return nothing;
    const noRequestBody = exchange.request.body.format === 'none';
    return html`<section class="validate-exchange">
      <h2>Validate</h2>
      <p class="muted">The body of the exchange, against the base specification or a profile of the IGs of a suite – as a run would validate it.</p>
      <div class="row">
        <select aria-label="What is validated" class="target" .value=${this.target} @change=${(e: Event) => (this.target = val(e) as 'response' | 'request')}>
          <option value="response" ?selected=${this.target === 'response'}>the response</option>
          <option value="request" ?selected=${this.target === 'request'} ?disabled=${noRequestBody}>the request${noRequestBody ? ' (no body)' : ''}</option>
        </select>
        <select aria-label="Suite whose IGs are used" class="suite" .value=${this.suiteName} @change=${(e: Event) => void this.chooseSuite(val(e))}>
          <option value="">no suite – base specification</option>
          ${this.suites.map((s) => html`<option value=${s.name} ?selected=${s.name === this.suiteName}>${s.name}</option>`)}
        </select>
        ${this.suiteName === ''
          ? nothing
          : html`<select aria-label="Profile" class="profile" .value=${this.profile} @change=${(e: Event) => (this.profile = val(e))}>
              <option value="">the base specification</option>
              ${this.profiles.map((p) => html`<option value=${p.url} ?selected=${p.url === this.profile}>${p.name ?? p.id ?? p.url}</option>`)}
            </select>`}
        <button class="primary validate" ?disabled=${this.busy} @click=${this.validate}>${this.busy ? 'Validating…' : 'Validate'}</button>
      </div>
      ${this.suiteName !== '' && this.profiles.length === 0 ? html`<p class="muted">The IGs of the suite define no profile (or the suite has none), so it is the base specification.</p>` : nothing}
      <wb-problem .failure=${this.failure}></wb-problem>
      <wb-validation .view=${this.result} .heading=${`Validation of the ${this.target}`}></wb-validation>
    </section>`;
  }

  private async chooseSuite(name: string): Promise<void> {
    this.suiteName = name;
    this.profile = '';
    this.profiles = [];
    const suite = this.suites.find((s) => s.name === name);
    if (!suite) return;
    try {
      const lists = await Promise.all(suite.igs.map((id) => this.api.listIgProfiles(id)));
      if (this.suiteName === name) this.profiles = lists.flat();
      this.failure = undefined;
    } catch (e) {
      this.failure = describeError(e);
    }
  }

  private async validate(): Promise<void> {
    const exchange = this.exchange;
    if (!exchange) return;
    this.busy = true;
    try {
      this.result = await this.api.validateExchange(exchange.id, {
        target: this.target,
        suite: this.suiteName === '' ? undefined : this.suiteName,
        profile: this.suiteName === '' || this.profile === '' ? undefined : this.profile,
      });
      this.failure = undefined;
    } catch (e) {
      this.result = undefined;
      this.failure = describeError(e);
    } finally {
      this.busy = false;
    }
  }
}
customElements.define('wb-exchange-validate', WbExchangeValidate);
