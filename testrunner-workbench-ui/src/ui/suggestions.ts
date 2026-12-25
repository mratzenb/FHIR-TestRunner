import { LitElement, html, nothing, type PropertyValues } from 'lit';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import type { ExchangeView, SuggestionView, SuiteView } from '../api/types';
import { browserEventSource, type EventSourceFactory } from '../lib/follow';
import { describeError, type Failure } from '../lib/problems';
import { FIXTURE_SOURCES, exchangeRequest, initialSelection, outcomePill, toggled, type ExchangeOptions } from '../lib/suggestions';
import { READ_ONLY_REASON, base, checked, pill, val } from './common';
import './generation-run';
import type { WbGenerationRun } from './generation-run';
import './problem';

/**
 * A TestScript from the exchange that is shown (ADR-0034): what its response suggests to assert, each with what the runner would
 * decide about it on this response – by the engine's own evaluation. Only the status is ticked; the author ticks the rest. The
 * result is a draft, which the author looks at before anything enters the suite.
 */
export class WbSuggestions extends LitElement {
  static styles = [base];
  static properties = {
    exchange: { attribute: false },
    api: { attribute: false },
    eventSource: { attribute: false },
    suggestions: { state: true },
    selection: { state: true },
    suites: { state: true },
    suiteName: { state: true },
    options: { state: true },
    loading: { state: true },
    running: { state: true },
    failure: { state: true },
  };
  exchange: ExchangeView | undefined;
  api: ApiClient = api;
  eventSource: EventSourceFactory | undefined = browserEventSource();
  suggestions: SuggestionView[] = [];
  selection: ReadonlySet<string> = new Set();
  suites: SuiteView[] = [];
  suiteName = '';
  options: ExchangeOptions = { name: '', fixtureSource: 'auto', dropServerAssigned: true };
  loading = false;
  running = false;
  failure: Failure | undefined;

  connectedCallback(): void {
    super.connectedCallback();
    void this.loadSuites();
  }

  private async loadSuites(): Promise<void> {
    try {
      this.suites = await this.api.listSuites();
      if (this.suiteName === '' && this.suites[0]) this.suiteName = this.suites[0].name;
    } catch (e) {
      this.failure = describeError(e);
    }
  }

  protected willUpdate(changed: PropertyValues): void {
    if (changed.has('exchange')) {
      this.suggestions = [];
      this.selection = new Set();
      this.failure = undefined;
      if (this.exchange) void this.load(this.exchange.id);
    }
  }

  private async load(id: string): Promise<void> {
    this.loading = true;
    try {
      const suggestions = await this.api.assertionSuggestions(id);
      if (this.exchange?.id !== id) return;
      this.suggestions = suggestions;
      this.selection = initialSelection(suggestions);
    } catch (e) {
      this.failure = describeError(e);
    } finally {
      this.loading = false;
    }
  }

  render() {
    if (!this.exchange) return nothing;
    return html`<section class="suggestions">
      <h2>Generate a TestScript from this exchange</h2>
      <p class="muted">The request becomes an operation, its body a fixture, and the assertions you tick check the response. It is made as a draft: nothing is in a suite until you save it there.</p>
      <wb-problem .failure=${this.failure}></wb-problem>
      ${this.loading ? html`<p class="muted">Working out what to suggest…</p>` : nothing}
      <ul class="plain suggestion-list">${this.suggestions.map((s) => this.renderSuggestion(s))}</ul>
      ${this.suggestions.length > 0 ? this.renderChoices() : nothing}
      <wb-generation-run .api=${this.api} .suite=${this.suiteName} .eventSource=${this.eventSource} @run-change=${(e: CustomEvent<{ status: string } | undefined>) => (this.running = e.detail?.status === 'running')}></wb-generation-run>
    </section>`;
  }

  private renderSuggestion(s: SuggestionView) {
    const outcome = outcomePill(s);
    return html`<li class="suggestion" data-id=${s.id}>
      <label class="row">
        <input type="checkbox" .checked=${this.selection.has(s.id)} @change=${(e: Event) => (this.selection = toggled(this.selection, s.id, checked(e)))} />
        <span>${s.label}</span>
        ${outcome ? pill(outcome) : s.kind === 'variable' ? html`<span class="muted">keeps the id in a variable</span>` : nothing}
      </label>
      ${s.message ? html`<div class="muted suggestion-message">${s.message}</div>` : nothing} ${s.described ? html`<div class="muted mono">${s.described}</div>` : nothing}
    </li>`;
  }

  private renderChoices() {
    const set = (change: Partial<ExchangeOptions>): void => {
      this.options = { ...this.options, ...change };
    };
    const none = this.selection.size === 0;
    return html`<div class="row exchange-options">
        <div>
          <label for="name">Name of the TestScript (made from the exchange if empty)</label>
          <input id="name" class="name" .value=${this.options.name} @input=${(e: Event) => set({ name: val(e) })} />
        </div>
        <div>
          <label for="fixture-source">Fixture from</label>
          <select id="fixture-source" class="fixture-source" .value=${this.options.fixtureSource} @change=${(e: Event) => set({ fixtureSource: val(e) as ExchangeOptions['fixtureSource'] })}>
            ${FIXTURE_SOURCES.map((source) => html`<option ?selected=${source === this.options.fixtureSource}>${source}</option>`)}
          </select>
        </div>
        <div>
          <label for="suite">Suite</label>
          <select id="suite" class="suite" .value=${this.suiteName} @change=${(e: Event) => (this.suiteName = val(e))}>
            ${this.suites.map((s) => html`<option value=${s.name} ?selected=${s.name === this.suiteName}>${s.name}</option>`)}
          </select>
        </div>
      </div>
      <label class="row"><input type="checkbox" class="drop-server-assigned" .checked=${this.options.dropServerAssigned} @change=${(e: Event) => set({ dropServerAssigned: checked(e) })} /> drop what the server assigned from a response body (meta.versionId, meta.lastUpdated, meta.source)</label>
      ${none ? html`<p class="warn">Tick at least one assertion.</p>` : nothing}
      ${this.suites.find((s) => s.name === this.suiteName)?.writable === false
        ? html`<p class="warn read-only">${READ_ONLY_REASON} The draft can be made, but not saved to it.</p>`
        : nothing}
      ${this.suites.length === 0 ? html`<p class="warn">There is no suite to make the draft for. <a href="#/suites">Add one</a>.</p>` : nothing}
      <p><button class="primary start" ?disabled=${this.running || none || this.suiteName === ''} @click=${this.start}>Start</button></p>`;
  }

  private start(): void {
    const exchange = this.exchange;
    if (!exchange) return;
    const run = this.renderRoot.querySelector('wb-generation-run') as WbGenerationRun | null;
    void run?.start(exchangeRequest(exchange.id, this.suiteName, this.suggestions, this.selection, this.options));
  }
}
customElements.define('wb-suggestions', WbSuggestions);
