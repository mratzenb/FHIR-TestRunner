import { LitElement, css, html, nothing } from 'lit';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import type { RunPreview, RunView, ServerProfile, SuiteView } from '../api/types';
import { describeError, type Failure } from '../lib/problems';
import { buildStartRun, type RunForm } from '../lib/runs';
import { base, checked, val } from './common';
import './problem';

/** The detail of the event `run-started`: the run the workbench started. */
export type RunStarted = RunView;

/**
 * The form that starts a run (ADR-0028 P3): the suites, the server, the mode, what to select, the limits – and a preview of what
 * the run would do before anything starts. The environment variables a server profile refers to and the environment does not
 * have can be given here for this run only: they are held in this component, sent with the start and nowhere else, never put in
 * the address, never shown again, and cleared once the run has started.
 */
export class WbRunStart extends LitElement {
  static styles = [
    base,
    css`
      label.check {
        display: inline-flex;
        gap: 0.35rem;
        align-items: center;
        margin: 0;
        font-size: 0.9rem;
      }
      .fields + label.check {
        margin-top: var(--gap);
      }
      .fields {
        display: grid;
        grid-template-columns: repeat(auto-fit, minmax(14rem, 1fr));
        gap: 0.4rem 1rem;
      }
      .fields input:not([type='checkbox']),
      .fields select {
        width: 100%;
      }
      div.preview {
        border-top: 1px solid var(--line);
        margin-top: var(--gap);
      }
      pre {
        margin: 0.3rem 0;
        padding: 0.4rem 0.6rem;
        max-height: 24rem;
        overflow: auto;
        background: var(--soft);
        border-radius: 5px;
        font-size: 0.8rem;
      }
      ol.listed li {
        padding: 0.15rem 0;
        word-break: break-word;
      }
    `,
  ];
  static properties = {
    api: { attribute: false },
    suites: { attribute: false },
    servers: { attribute: false },
    runningId: { type: String },
    selected: { state: true },
    server: { state: true },
    mode: { state: true },
    testScripts: { state: true },
    tests: { state: true },
    parallelism: { state: true },
    timeoutSeconds: { state: true },
    testScriptTimeoutSeconds: { state: true },
    failFast: { state: true },
    validate: { state: true },
    preview: { state: true },
    stale: { state: true },
    missing: { state: true },
    secrets: { state: true },
    previewing: { state: true },
    starting: { state: true },
    failure: { state: true },
  };
  api: ApiClient = api;
  suites: SuiteView[] = [];
  servers: ServerProfile[] = [];
  /** The run of this page that is on its way: the start is off while there is one. */
  runningId: string | undefined;
  selected: string[] = [];
  server = '';
  mode = 'run';
  testScripts = '';
  tests = '';
  parallelism = '';
  timeoutSeconds = '';
  testScriptTimeoutSeconds = '';
  failFast = false;
  validate = '';
  preview: RunPreview | undefined;
  /** The form changed after the preview was made. */
  stale = false;
  /** The names that are asked for: those the preview said are missing, and those a value was typed for. */
  missing: string[] = [];
  /** What was typed for them; only here and in the input, until the run has started. */
  secrets: Record<string, string> = {};
  previewing = false;
  starting = false;
  failure: Failure | undefined;

  private touched = false;

  protected willUpdate(changed: Map<PropertyKey, unknown>): void {
    if (!changed.has('suites')) return;
    const names = new Set(this.suites.map((s) => s.name));
    this.selected = this.selected.filter((name) => names.has(name));
    // the one suite there is, is the one to run, unless the person has chosen
    if (this.suites.length === 1 && !this.touched) this.selected = [...names];
  }

  private form(): RunForm {
    return {
      suites: this.selected,
      server: this.server,
      mode: this.mode,
      testScripts: this.testScripts,
      tests: this.tests,
      parallelism: this.parallelism,
      timeoutSeconds: this.timeoutSeconds,
      testScriptTimeoutSeconds: this.testScriptTimeoutSeconds,
      failFast: this.failFast,
      validate: this.validate,
      missingEnvironment: this.missing,
      secrets: this.secrets,
    };
  }

  /** What was typed in the form is no longer what the preview was made of. */
  private edited(): void {
    if (this.preview) this.stale = true;
  }

  /** The handler of a field of the form that holds text. */
  private text(key: 'server' | 'mode' | 'testScripts' | 'tests' | 'parallelism' | 'timeoutSeconds' | 'testScriptTimeoutSeconds' | 'validate'): (e: Event) => void {
    return (e) => {
      this[key] = val(e);
      this.edited();
    };
  }

  private chooseSuite(name: string, on: boolean): void {
    this.touched = true;
    this.selected = on ? [...this.selected.filter((s) => s !== name), name] : this.selected.filter((s) => s !== name);
    this.edited();
  }

  private async previewRun(): Promise<void> {
    this.failure = undefined;
    this.previewing = true;
    try {
      const preview = await this.api.previewRun(buildStartRun(this.form()));
      const given = this.missing.filter((name) => (this.secrets[name] ?? '') !== '');
      this.missing = [...new Set([...preview.missingEnvironment, ...given])];
      this.secrets = Object.fromEntries(this.missing.flatMap((name) => (this.secrets[name] === undefined ? [] : [[name, this.secrets[name]]])));
      this.preview = preview;
      this.stale = false;
    } catch (e) {
      this.failure = describeError(e);
    } finally {
      this.previewing = false;
    }
  }

  private async startRun(): Promise<void> {
    this.failure = undefined;
    this.starting = true;
    try {
      const view = await this.api.startRun(buildStartRun(this.form()));
      this.secrets = {};
      this.missing = [];
      this.preview = undefined;
      this.stale = false;
      this.dispatchEvent(new CustomEvent<RunStarted>('run-started', { detail: view, bubbles: true, composed: true }));
    } catch (e) {
      this.failure = describeError(e);
    } finally {
      this.starting = false;
    }
  }

  render() {
    const busy = this.starting || this.runningId !== undefined;
    return html`<form class="run-start" @submit=${(e: Event) => e.preventDefault()}>
      <h3>Start a run</h3>
      ${this.renderSuites()}
      <div class="fields">
        <div>
          <label for="run-server">Server</label>
          <select id="run-server" class="run-server" @change=${this.text('server')}>
            <option value="" ?selected=${this.server === ''}>each suite's own server</option>
            ${this.servers.map((s) => html`<option value=${s.id} title=${s.baseUrl} ?selected=${this.server === s.id}>${s.name}</option>`)}
          </select>
        </div>
        <div>
          <label for="run-mode">Mode</label>
          <select id="run-mode" class="run-mode" @change=${this.text('mode')}>
            <option value="run" ?selected=${this.mode === 'run'}>run</option>
            <option value="check" ?selected=${this.mode === 'check'}>check</option>
          </select>
          <span class="muted">A check loads and checks the TestScripts and sends nothing; it needs no server.</span>
        </div>
        <div>
          <label for="run-testscripts">TestScripts</label>
          <input id="run-testscripts" class="run-testscripts" .value=${this.testScripts} placeholder="globs on file name, name or url, e.g. Patient-*.json; empty runs all" @input=${this.text('testScripts')} />
        </div>
        <div>
          <label for="run-tests">Tests</label>
          <input id="run-tests" class="run-tests" .value=${this.tests} placeholder="globs on test names, e.g. read-*; setup and teardown always run; empty runs all" @input=${this.text('tests')} />
        </div>
        <div>
          <label for="run-parallelism">Parallelism</label>
          <input id="run-parallelism" class="run-parallelism" type="number" min="1" max="32" step="1" placeholder="1" .value=${this.parallelism} @input=${this.text('parallelism')} />
        </div>
        <div>
          <label for="run-timeout">Time limit of the run (seconds)</label>
          <input id="run-timeout" class="run-timeout" type="number" min="1" step="1" placeholder="none" .value=${this.timeoutSeconds} @input=${this.text('timeoutSeconds')} />
        </div>
        <div>
          <label for="run-testscript-timeout">Time limit of each TestScript (seconds)</label>
          <input id="run-testscript-timeout" class="run-testscript-timeout" type="number" min="1" step="1" placeholder="none" .value=${this.testScriptTimeoutSeconds} @input=${this.text('testScriptTimeoutSeconds')} />
        </div>
        <div>
          <label for="run-validate">Validate the TestScripts first</label>
          <select id="run-validate" class="run-validate" @change=${this.text('validate')}>
            <option value="" ?selected=${this.validate === ''}>default (where a validator is available)</option>
            <option value="true" ?selected=${this.validate === 'true'}>yes</option>
            <option value="false" ?selected=${this.validate === 'false'}>no</option>
          </select>
        </div>
      </div>
      <label class="check"><input type="checkbox" class="run-failfast" .checked=${this.failFast} @change=${(e: Event) => {
            this.failFast = checked(e);
            this.edited();
          }} /> Fail fast: start no further TestScript after the first that fails or errors</label>
      <wb-problem .failure=${this.failure}></wb-problem>
      <div class="row">
        <button type="button" class="preview" ?disabled=${this.previewing} @click=${() => void this.previewRun()}>${this.previewing ? 'Previewing…' : 'Preview'}</button>
        <button type="button" class="primary start" ?disabled=${busy} @click=${() => void this.startRun()}>${this.starting ? 'Starting…' : 'Start'}</button>
        ${this.starting
          ? html`<span class="muted start-why">Starting the run…</span>`
          : this.runningId !== undefined
            ? html`<span class="muted start-why">Run ${this.runningId} is running: wait for it to end, or cancel it. One run runs at a time.</span>`
            : nothing}
      </div>
      ${this.preview ? this.renderPreview(this.preview) : nothing}
    </form>`;
  }

  private renderSuites() {
    if (this.suites.length === 0) return html`<p class="muted">There is no suite yet. <a href="#/suites">Add one</a>: a folder of TestScripts with the IGs it is validated against.</p>`;
    return html`<fieldset class="suite-choice">
      <legend>Suites, in this order</legend>
      <div class="row">
        ${this.suites.map(
          (s) => html`<span class="row"
            ><label class="check"><input type="checkbox" class="run-suite" value=${s.name} .checked=${this.selected.includes(s.name)} @change=${(e: Event) => this.chooseSuite(s.name, checked(e))} />${s.name}</label
            ><span class="muted">${s.fhirVersion} · ${s.server ? `server ${s.server}` : 'no server'}</span></span
          >`,
        )}
      </div>
    </fieldset>`;
  }

  private renderPreview(preview: RunPreview) {
    return html`<div class="preview">
      <h3>Preview</h3>
      ${this.stale ? html`<p class="warn stale">The form has changed since this preview: preview again.</p>` : nothing}
      ${preview.ready ? html`<p class="ok ready">Nothing keeps this ${preview.mode} from starting.</p>` : html`<p class="bad not-ready">This ${preview.mode} cannot start as it is:</p>`}
      ${preview.problems.length > 0 ? html`<ul class="plain problems">${preview.problems.map((p) => html`<li class="bad">${p}</li>`)}</ul>` : nothing}
      ${preview.warnings.length > 0 ? html`<ul class="plain warnings">${preview.warnings.map((w) => html`<li class="warn">${w}</li>`)}</ul>` : nothing}
      ${this.renderMissing()}
      ${preview.suites.length > 0
        ? html`<h3>Suites</h3>
            <ul class="plain suites">
              ${preview.suites.map(
                (s) => html`<li>
                  <strong>${s.name}</strong> · FHIR ${s.fhirVersion} · ${s.serverUrl ? `server ${s.server ?? ''} ${s.serverUrl}` : 'no server'} · IGs ${s.igs.length > 0 ? s.igs.join(', ') : 'none'}
                  ${s.destinations.length > 0 ? html`<div class="muted destinations">Destinations: ${s.destinations.map((d) => `${d.index} → ${d.server} ${d.serverUrl}`).join(', ')}</div>` : nothing}
                  ${s.validatorCost ? html`<div class="muted">${s.validatorCost}</div>` : nothing}
                </li>`,
              )}
            </ul>`
        : nothing}
      ${preview.testScripts.length > 0
        ? html`<h3>${preview.testScripts.length} TestScript${preview.testScripts.length === 1 ? '' : 's'}, in the order of the run</h3>
            <ol class="listed">
              ${preview.testScripts.map(
                (t) => html`<li class=${t.problem ? 'bad' : ''}>
                  <span class="mono">${t.file}</span> ${t.name ?? ''} <span class="muted">(${t.suite}) · ${t.testCount} test${t.testCount === 1 ? '' : 's'}${t.tests.length > 0 ? `: ${t.tests.join(', ')}` : ''}${t.destinations.length > 1 ? ` · servers ${t.destinations.join(', ')}` : ''}</span>
                  ${t.problem ? html`<div class="bad">${t.problem}</div>` : nothing}
                </li>`,
              )}
            </ol>`
        : nothing}
      ${preview.effectiveConfig
        ? html`<details class="effective-config">
            <summary>Configuration this run would write</summary>
            <pre>${preview.effectiveConfig}</pre>
          </details>`
        : nothing}
    </div>`;
  }

  private renderMissing() {
    if (this.missing.length === 0) return nothing;
    return html`<div class="missing box warn">
      <p>
        A server profile refers to environment variables that are not set. They can be given here for this run only: kept in memory, never written, not to the effective
        configuration, not to a log – and gone once the run has started.
      </p>
      ${this.missing.map(
        (name) => html`<label class="secret-field">${name}
          <input class="secret" type="password" autocomplete="new-password" spellcheck="false" data-name=${name} .value=${this.secrets[name] ?? ''} @input=${(e: Event) => (this.secrets = { ...this.secrets, [name]: val(e) })} />
        </label>`,
      )}
    </div>`;
  }
}
customElements.define('wb-run-start', WbRunStart);
