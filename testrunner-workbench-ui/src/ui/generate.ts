import { LitElement, html, nothing } from 'lit';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import type { GeneratorView } from '../api/types';
import { browserEventSource, type EventSourceFactory, type RunState } from '../lib/follow';
import { defaultValues, optionProblems, type OptionValues } from '../lib/options';
import { describeError, type Failure } from '../lib/problems';
import { acceptedKinds, parseSeed, startRequest, TARGET_LABELS, targetProblem, type TargetInput, type TargetKind } from '../lib/target';
import { READ_ONLY_REASON, base, pill, val } from './common';
import './generation-run';
import type { WbGenerationRun } from './generation-run';
import './options-form';
import './problem';

/**
 * The generators (ADR-0037): whatever the workbench has – its own and those of other projects – each with the form its
 * options declare and the target forms it accepts. Nothing here knows a generator by name; what it makes is a draft.
 */
export class WbGenerate extends LitElement {
  static styles = [base];
  static properties = {
    api: { attribute: false },
    suite: { type: String },
    writable: { type: Boolean },
    eventSource: { attribute: false },
    generators: { state: true },
    generatorId: { state: true },
    values: { state: true },
    kind: { state: true },
    target: { state: true },
    version: { state: true },
    seed: { state: true },
    running: { state: true },
    failure: { state: true },
  };
  api: ApiClient = api;
  suite = '';
  /** Whether the suite is below the workspace; a draft for one that is not cannot be saved to it. */
  writable = true;
  eventSource: EventSourceFactory | undefined = browserEventSource();
  generators: GeneratorView[] = [];
  generatorId = '';
  values: OptionValues = {};
  kind: TargetKind = 'profile';
  target: TargetInput = { reference: '', exchanges: '', text: '' };
  version = '';
  seed = '';
  running = false;
  failure: Failure | undefined;

  connectedCallback(): void {
    super.connectedCallback();
    void this.load();
  }

  private async load(): Promise<void> {
    try {
      this.generators = await this.api.listGenerators();
      const first = this.generators.find((g) => g.enabled) ?? this.generators[0];
      if (first && this.generatorId === '') this.choose(first.id);
      this.failure = undefined;
    } catch (e) {
      this.failure = describeError(e);
    }
  }

  private get generator(): GeneratorView | undefined {
    return this.generators.find((g) => g.id === this.generatorId);
  }

  private choose(id: string): void {
    this.generatorId = id;
    const generator = this.generators.find((g) => g.id === id);
    this.values = defaultValues(generator?.options ?? []);
    this.kind = (generator ? acceptedKinds(generator)[0] : undefined) ?? 'profile';
    this.version = '';
  }

  render() {
    const generator = this.generator;
    return html`<section>
      <h2>Generate for ${this.suite}</h2>
      <p class="muted">A generator makes a draft – TestScripts and the fixtures they refer to. Nothing is written into the suite until the draft is saved.</p>
      ${this.writable ? nothing : html`<div class="box warn read-only" role="note"><strong>Read only.</strong> ${READ_ONLY_REASON} A draft can still be made – it is kept in the workspace – but it cannot be saved to this suite.</div>`}
      <wb-problem .failure=${this.failure}></wb-problem>
      ${this.generators.length === 0 ? html`<p class="muted">There is no generator.</p>` : nothing}
      ${generator ? this.renderGenerator(generator) : nothing}
      <wb-generation-run .api=${this.api} .suite=${this.suite} .eventSource=${this.eventSource} @run-change=${this.onRun}></wb-generation-run>
    </section>`;
  }

  private renderGenerator(generator: GeneratorView) {
    const kinds = acceptedKinds(generator);
    const targetIssue = kinds.length === 0 ? 'This generator accepts no target this workbench can give.' : targetProblem(this.kind, this.target);
    const seed = parseSeed(this.seed);
    const issues = optionProblems(generator.options, this.values);
    const blocked = !generator.enabled || this.running || this.suite === '' || targetIssue !== undefined || seed.problem !== undefined || Object.keys(issues).length > 0;
    return html`<label for="generator">Generator</label>
      <select id="generator" class="generator" .value=${this.generatorId} @change=${(e: Event) => this.choose(val(e))}>
        ${this.generators.map((g) => html`<option value=${g.id} ?selected=${g.id === this.generatorId}>${g.label}${g.enabled ? '' : ' (off)'}</option>`)}
      </select>
      <div class="generator-info">
        <p>${generator.description}</p>
        <div class="row">
          <span class="muted">version ${generator.version}</span>
          ${generator.builtIn ? html`<span class="pill neutral">built in</span>` : nothing}
          ${generator.deterministic ? pill({ tone: 'ok', label: 'deterministic' }) : pill({ tone: 'warn', label: 'may differ between runs – give a seed' })}
          ${generator.local ? pill({ tone: 'neutral', label: 'local only' }) : nothing}
          <span class="muted">FHIR ${generator.versions.join(', ')}</span>
        </div>
        <div class="row accepts"><span class="muted">Accepts</span>${generator.accepts.map((kind) => html`<span class="pill">${kind}</span>`)}</div>
        ${generator.enabled ? nothing : html`<div class="box warn disabled-reason" role="alert"><strong>Off.</strong> ${generator.problem ?? 'This generator is not enabled.'}</div>`}
      </div>
      <h3>Target</h3>
      ${kinds.length > 1
        ? html`<select aria-label="Kind of target" class="target-kind" .value=${this.kind} @change=${(e: Event) => (this.kind = val(e) as TargetKind)}>${kinds.map((k) => html`<option value=${k} ?selected=${k === this.kind}>${TARGET_LABELS[k]}</option>`)}</select>`
        : nothing}
      ${this.renderTarget(kinds.length > 0 ? this.kind : undefined)} ${targetIssue ? html`<p class="warn">${targetIssue}</p>` : nothing}
      <div class="row">
        <div>
          <label for="version">FHIR version</label>
          <select id="version" class="version" .value=${this.version} @change=${(e: Event) => (this.version = val(e))}>
            <option value="">the suite's, else the newest</option>
            ${generator.versions.map((v) => html`<option value=${v} ?selected=${v === this.version}>${v}</option>`)}
          </select>
        </div>
        <div>
          <label for="seed">Seed (optional, a whole number)</label>
          <input id="seed" class="seed" type="number" step="1" .value=${this.seed} @input=${(e: Event) => (this.seed = val(e))} />
        </div>
      </div>
      ${seed.problem ? html`<p class="warn">${seed.problem}</p>` : nothing}
      <h3>Options</h3>
      <wb-options-form .options=${generator.options} .values=${this.values} @values-change=${(e: CustomEvent<OptionValues>) => (this.values = e.detail)}></wb-options-form>
      <p><button class="primary start" ?disabled=${blocked} @click=${() => this.start(generator)}>Start</button></p>`;
  }

  private renderTarget(kind: TargetKind | undefined) {
    const set = (change: Partial<TargetInput>): void => {
      this.target = { ...this.target, ...change };
    };
    switch (kind) {
      case 'exchange':
        return html`<label for="target-exchanges">Exchange ids of the explorer, one per line</label>
          <textarea id="target-exchanges" class="wide mono target-exchanges" rows="2" placeholder="REQ-0001" .value=${this.target.exchanges} @input=${(e: Event) => set({ exchanges: val(e) })}></textarea>`;
      case 'capability-statement':
        return html`<label for="target-text">The CapabilityStatement – its text, JSON or XML</label>
          <textarea id="target-text" class="wide mono target-text" rows="6" .value=${this.target.text ?? ''} @input=${(e: Event) => set({ text: val(e) })}></textarea>
          <label for="target-exchange">or the id of the exchange of the explorer that read it (<code>GET …/metadata</code>)</label>
          <input id="target-exchange" class="wide mono target-exchange" placeholder="REQ-0001" .value=${this.target.exchanges} @input=${(e: Event) => set({ exchanges: val(e) })} />
          <p class="muted">The generator is given the statement as data, never a URL to read it from. A statement the explorer read has passed the server's credentials in the explorer, not here.</p>`;
      case 'profile':
      case 'resource-type':
      case 'server':
        return html`<label for="target-reference">${TARGET_LABELS[kind]}</label>
          <input id="target-reference" class="wide mono target-reference" .value=${this.target.reference} @input=${(e: Event) => set({ reference: val(e) })} />`;
      default:
        return nothing;
    }
  }

  private onRun(event: CustomEvent<RunState | undefined>): void {
    this.running = event.detail?.status === 'running';
  }

  private start(generator: GeneratorView): void {
    const run = this.renderRoot.querySelector('wb-generation-run') as WbGenerationRun | null;
    void run?.start(startRequest({ generator, suite: this.suite, version: this.version, kind: this.kind, target: this.target, values: this.values, seed: this.seed }));
  }
}
customElements.define('wb-generate', WbGenerate);
