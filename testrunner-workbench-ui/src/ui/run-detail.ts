import { LitElement, css, html, nothing, type PropertyValues, type TemplateResult } from 'lit';
import { api } from '../api/instance';
import { runReportUrl, type ApiClient } from '../api/client';
import type { ActionView, PhaseMessageView, PhaseView, RawExchange, TestScriptView } from '../api/types';
import { browserEventSource, type EventSourceFactory } from '../lib/follow';
import { describeError, type Failure } from '../lib/problems';
import { authorHash } from '../lib/route';
import {
  followRun,
  formatSpan,
  formatStarted,
  fractionDone,
  isActive,
  liveFromView,
  outcomeCounts,
  outcomePill,
  runStatePill,
  testScriptStatePill,
  type LiveRun,
  type RunState,
} from '../lib/runs';
import { base, pill } from './common';
import './problem';

type FileKind = 'report' | 'config' | 'log';

type ExchangeState = { status: 'loading' } | { status: 'loaded'; exchange: RawExchange } | { status: 'failed'; failure: Failure };

/**
 * One run: while it runs, how far it is and what it does (followed by server-sent events, by polling where there are none), when
 * it has ended its TestScripts with their phases and actions, the exchange behind each request id, and its files – the HTML report
 * in a frame that may do nothing, the configuration it ran with, the log. Everything of a run is shown as text.
 */
export class WbRunDetail extends LitElement {
  static styles = [
    base,
    css`
      progress {
        width: 100%;
        max-width: 28rem;
      }
      .counts span {
        font-weight: 600;
      }
      .counts span.zero {
        font-weight: normal;
        opacity: 0.6;
      }
      ul.feed {
        max-height: 12rem;
        overflow: auto;
        border: 1px solid var(--line);
        border-radius: 5px;
        padding: 0.3rem 0.6rem;
        font-size: 0.85rem;
      }
      .testscript {
        border-top: 1px solid var(--line);
        padding: 0.8rem 0;
      }
      details.phases {
        margin-top: 0.5rem;
      }
      .phase {
        margin: 0.8rem 0 1rem 1rem;
      }
      .action {
        margin: 0.5rem 0 0.5rem 1rem;
        padding-left: 0.5rem;
        border-left: 2px solid var(--line);
      }
      .action.warn {
        border-left-color: var(--warn);
      }
      .exchange {
        margin: 0.6rem 0 0.6rem 1rem;
        border: 1px solid var(--line);
        border-radius: 5px;
        padding: 0.3rem 0.8rem;
      }
      pre {
        margin: 0.6rem 0;
        padding: 0.5rem 0.7rem;
        max-height: 24rem;
        overflow: auto;
        white-space: pre-wrap;
        word-break: break-all;
        background: var(--soft);
        border-radius: 5px;
        font-size: 0.8rem;
      }
      pre.error {
        color: var(--bad);
      }
      iframe.report {
        width: 100%;
        height: 38rem;
        border: 1px solid var(--line);
        border-radius: 5px;
        background: white;
      }
      .message {
        font-size: 0.85rem;
        word-break: break-word;
      }
    `,
  ];
  static properties = {
    api: { attribute: false },
    runId: { type: String },
    eventSource: { attribute: false },
    pollMillis: { type: Number },
    live: { state: true },
    failure: { state: true },
    stopping: { state: true },
    cancelling: { state: true },
    exchanges: { state: true },
    openKeys: { state: true },
    shown: { state: true },
    texts: { state: true },
    fileFailure: { state: true },
    fixtureNote: { state: true },
  };
  api: ApiClient = api;
  runId = '';
  eventSource: EventSourceFactory | undefined = browserEventSource();
  pollMillis = 500;
  live: LiveRun | undefined;
  failure: Failure | undefined;
  /** The workbench has been asked to cancel; the events do not say so, so it is kept here until the run ends. */
  stopping = false;
  cancelling = false;
  exchanges: Record<string, ExchangeState> = {};
  openKeys: ReadonlySet<string> = new Set();
  shown: ReadonlySet<FileKind> = new Set();
  texts: Partial<Record<'config' | 'log', string>> = {};
  fileFailure: Failure | undefined;
  /** Why the fixture of a message cannot be opened. */
  fixtureNote: { key: string; text: string } | undefined;

  private stopFollowing: (() => void) | undefined;

  connectedCallback(): void {
    super.connectedCallback();
    // moved in the page: what was followed was stopped when it left
    if (this.hasUpdated && this.runId) void this.load(this.runId);
  }

  disconnectedCallback(): void {
    super.disconnectedCallback();
    this.stopFollowing?.();
    this.stopFollowing = undefined;
  }

  protected willUpdate(changed: PropertyValues<this>): void {
    if (changed.has('runId') && this.runId) void this.load(this.runId);
  }

  private async load(id: string): Promise<void> {
    this.stopFollowing?.();
    this.stopFollowing = undefined;
    this.live = undefined;
    this.failure = undefined;
    this.stopping = false;
    this.cancelling = false;
    this.exchanges = {};
    this.openKeys = new Set();
    this.shown = new Set();
    this.texts = {};
    this.fileFailure = undefined;
    this.fixtureNote = undefined;
    try {
      const view = await this.api.getRun(id);
      if (this.runId !== id) return;
      this.stopping = view.state === 'stopping';
      this.setLive(liveFromView(view));
      if (isActive(view.state)) {
        this.stopFollowing = followRun(
          id,
          { onChange: (live) => this.setLive(live), onError: (e) => (this.failure = describeError(e)) },
          { api: this.api, eventSource: this.eventSource, pollMillis: this.pollMillis, initial: view },
        );
      }
    } catch (e) {
      if (this.runId === id) this.failure = describeError(e);
    }
  }

  private setLive(live: LiveRun): void {
    this.live = live;
    this.dispatchEvent(new CustomEvent<LiveRun>('run-change', { detail: live, bubbles: true, composed: true }));
  }

  private stateOf(live: LiveRun): RunState {
    return live.state === 'running' && this.stopping ? 'stopping' : live.state;
  }

  protected updated(): void {
    const feed = this.renderRoot.querySelector('ul.feed');
    if (feed) feed.scrollTop = feed.scrollHeight;
  }

  render() {
    const live = this.live;
    if (!live) return html`<wb-problem .failure=${this.failure}></wb-problem>${this.failure || !this.runId ? nothing : html`<p class="muted loading">Loading ${this.runId}…</p>`}`;
    const state = this.stateOf(live);
    const view = live.view;
    return html`<section class="run-detail">
      <wb-problem .failure=${this.failure}></wb-problem>
      <div class="row">
        <strong class="run-id mono">${live.id}</strong>
        ${pill(runStatePill(state, live.outcome), 'run-state')}
        ${live.outcome ? pill(outcomePill(live.outcome), 'run-outcome') : nothing}
        ${state === 'running' ? html`<button class="cancel danger" ?disabled=${this.cancelling} @click=${() => void this.cancel()}>Cancel</button>` : nothing}
      </div>
      ${state === 'stopping' ? html`<p class="stopping warn">Stopping: the running request finishes first, then the teardown runs</p>` : nothing}
      ${view
        ? html`<p class="muted run-meta">
            ${view.mode === 'check' ? 'check – nothing was sent' : 'run'} · started ${formatStarted(view.startedAt)}${view.durationMs === undefined ? '' : ` · took ${formatSpan(view.durationMs)}`}
            · suites ${view.suites.join(', ') || 'none'}${view.servers.length > 0 ? ` · servers ${view.servers.join(', ')}` : ''}
          </p>`
        : nothing}
      <p class="counts">${live.counts.finished} of ${live.counts.total} TestScripts ended: ${this.renderCounts(live)}</p>
      ${isActive(state) ? html`<progress class="run-progress" max="1" .value=${fractionDone(live.counts)}></progress>` : nothing}
      ${this.renderOutcome(live, state)}
      ${isActive(state) || live.feed.length > 0 ? this.renderFeed(live, isActive(state)) : nothing}
      ${view ? this.renderTestScripts(view.testScripts) : nothing}
      ${view ? this.renderFiles(live.id, view.report, view.effectiveConfig, view.log) : nothing}
    </section>`;
  }

  private renderCounts(live: LiveRun) {
    return outcomeCounts(live.counts).map(({ label, tone }, i) => html`${i === 0 ? '' : ', '}<span class=${tone ?? 'zero'}>${label}</span>`);
  }

  private renderOutcome(live: LiveRun, state: RunState) {
    switch (state) {
      case 'failed':
        return html`<p class="run-error bad">The runner failed: ${live.error ?? 'no reason was given'}</p>`;
      case 'stopped':
        return html`<p class="warn">The run was cancelled in the workbench; the TestScripts that were running ended at their next action and their teardown ran.</p>`;
      case 'incomplete':
        return html`<p class="warn">The folder of this run has no result: it is still running elsewhere, or it did not end.</p>`;
      default:
        return nothing;
    }
  }

  private renderFeed(live: LiveRun, active: boolean) {
    return html`<h3>Activity</h3>
      ${active && live.via === 'polling' ? html`<p class="muted">Following by polling: the activity feed needs the event stream.</p>` : nothing}
      <ul class="plain feed">
        ${live.feed.map((entry) => html`<li class=${entry.warning ? 'warn' : entry.outcome === 'fail' || entry.outcome === 'error' ? 'bad' : ''}>${entry.message}</li>`)}
      </ul>`;
  }

  private renderTestScripts(testScripts: readonly TestScriptView[]) {
    if (testScripts.length === 0) return nothing;
    return html`<h3>TestScripts</h3>${testScripts.map((ts) => this.renderTestScript(ts))}`;
  }

  private renderTestScript(ts: TestScriptView) {
    return html`<div class="testscript" data-index=${ts.index}>
      <div class="row">
        <strong class="ts-name">${ts.name ?? ts.file}</strong>
        ${ts.name === undefined ? nothing : html`<span class="muted mono ts-file">${ts.file}</span>`}
        <span class="muted">${ts.suite}</span>
        ${pill(testScriptStatePill(ts.state, ts.outcome), 'state')}
        ${ts.outcome ? pill(outcomePill(ts.outcome), 'outcome') : nothing}
        <span class="muted duration">${formatSpan(ts.durationMs)}</span>
        <span class="muted mono servers">${ts.servers.join(', ')}</span>
      </div>
      ${ts.state === 'finished' && ts.phases.length > 0 ? this.renderPhases(ts) : nothing}
    </div>`;
  }

  private renderPhases(ts: TestScriptView) {
    return html`<details class="phases">
      <summary>${ts.phases.length} phase${ts.phases.length === 1 ? '' : 's'}</summary>
      ${ts.phases.map((phase, p) => this.renderPhase(phase, ts, p))}
    </details>`;
  }

  private renderPhase(phase: PhaseView, ts: TestScriptView, p: number) {
    return html`<div class="phase">
      <div class="row">
        <strong class="phase-kind">${phase.kind}</strong>
        <span class="phase-name">${phase.name}</span>
        ${pill(outcomePill(phase.outcome), 'outcome')}
        <span class="muted">${formatSpan(phase.durationMs)} · ${phase.assertionCount} assertion${phase.assertionCount === 1 ? '' : 's'}</span>
      </div>
      ${phase.messages.length > 0
        ? html`<ul class="plain messages">
            ${phase.messages.map((message, m) => html`<li class=${message.warning ? 'warn' : ''}>${this.renderMessage(message, `m:${ts.index}:${p}:${m}`, ts)}</li>`)}
          </ul>`
        : nothing}
      ${phase.actions.map((action, a) => this.renderAction(action, `a:${ts.index}:${p}:${a}`))}
    </div>`;
  }

  /** What the run says about the phase as a whole, with the request it is about: a fixture that could not be created has no action. */
  private renderMessage(message: PhaseMessageView, key: string, ts: TestScriptView) {
    const { requestId, fixture } = message;
    return html`<div class="row">
        <span class="message-text">${message.text}</span>
        ${message.warning ? html`<span class="pill warn">warning</span>` : nothing}
        ${requestId === undefined ? nothing : this.requestButton(requestId, key)}
        ${fixture === undefined ? nothing : html`<button class="link open-fixture" type="button" title="Open the file of the fixture in Author" @click=${() => void this.openFixture(ts, fixture, key)}>open fixture ${fixture}</button>`}
      </div>
      ${this.fixtureNote?.key === key ? html`<p class="muted fixture-note">${this.fixtureNote.text}</p>` : nothing}
      ${requestId !== undefined && this.openKeys.has(key) ? this.renderExchange(requestId) : nothing}`;
  }

  /** A run knows a fixture by its id in the TestScript; the suite knows which file that is now. */
  private async openFixture(ts: TestScriptView, fixture: string, key: string): Promise<void> {
    this.fixtureNote = undefined;
    try {
      const entries = await this.api.listFixtures(ts.suite);
      const entry = entries.find((e) => e.usedBy.some((use) => use.testScript === ts.file && use.fixtureId === fixture));
      if (entry) window.location.hash = authorHash(ts.suite, 'fixtures', entry.file);
      else this.fixtureNote = { key, text: `No file of the suite ${ts.suite} is the fixture ${fixture} of ${ts.file}: it is contained in the TestScript, or the suite has changed since the run.` };
    } catch (e) {
      this.fixtureNote = { key, text: describeError(e).messages.join(' ') };
    }
  }

  private renderAction(action: ActionView, key: string) {
    const open = action.requestId !== undefined && this.openKeys.has(key);
    return html`<div class="action ${action.warning ? 'warn' : ''}">
      <div class="row">
        <span class="muted action-kind">${action.kind}</span>
        <span class="description">${action.description}</span>
        ${pill(outcomePill(action.outcome), 'outcome')}
        ${action.warning ? html`<span class="pill warn">warning</span>` : nothing}
        ${action.requestId === undefined ? nothing : this.requestButton(action.requestId, key)}
      </div>
      ${action.message ? html`<div class="message ${action.warning ? 'warn' : ''}">${action.message}</div>` : nothing}
      ${open && action.requestId !== undefined ? this.renderExchange(action.requestId) : nothing}
    </div>`;
  }

  private requestButton(requestId: string, key: string): TemplateResult {
    return html`<button class="link request-id" type="button" aria-expanded=${this.openKeys.has(key) ? 'true' : 'false'} @click=${() => void this.toggleExchange(key, requestId)}>${requestId}</button>`;
  }

  private renderExchange(requestId: string): TemplateResult {
    const state = this.exchanges[requestId];
    return html`<div class="exchange" data-request-id=${requestId}>
      ${state?.status === 'loaded'
        ? html`<pre class="request">${state.exchange.request}</pre>
            <pre class="response">${state.exchange.response}</pre>
            ${state.exchange.error ? html`<pre class="error">${state.exchange.error}</pre>` : nothing}`
        : state?.status === 'failed'
          ? html`<wb-problem .failure=${state.failure}></wb-problem>`
          : html`<p class="muted">Loading ${requestId}…</p>`}
    </div>`;
  }

  private async toggleExchange(key: string, requestId: string): Promise<void> {
    const open = new Set(this.openKeys);
    if (open.has(key)) {
      open.delete(key);
      this.openKeys = open;
      return;
    }
    open.add(key);
    this.openKeys = open;
    const known = this.exchanges[requestId]?.status;
    if (known === 'loaded' || known === 'loading') return;
    const id = this.runId;
    this.exchanges = { ...this.exchanges, [requestId]: { status: 'loading' } };
    try {
      const exchange = await this.api.runExchange(id, requestId);
      if (this.runId === id) this.exchanges = { ...this.exchanges, [requestId]: { status: 'loaded', exchange } };
    } catch (e) {
      if (this.runId === id) this.exchanges = { ...this.exchanges, [requestId]: { status: 'failed', failure: describeError(e) } };
    }
  }

  private renderFiles(id: string, report: boolean, config: boolean, log: boolean) {
    if (!report && !config && !log) return nothing;
    const toggle = (kind: FileKind, label: string) => html`<button class="show-${kind}" type="button" aria-expanded=${this.shown.has(kind) ? 'true' : 'false'} @click=${() => void this.toggleFile(kind)}>${this.shown.has(kind) ? 'Hide' : 'Show'} ${label}</button>`;
    return html`<h3>Files of the run</h3>
      <div class="row files">
        ${report ? html`${toggle('report', 'report')}<a class="report-link" href=${runReportUrl(id)} target="_blank" rel="noopener">open the report in its own tab</a>` : nothing}
        ${config ? toggle('config', 'effective configuration') : nothing}
        ${log ? toggle('log', 'log') : nothing}
      </div>
      <wb-problem .failure=${this.fileFailure}></wb-problem>
      ${report && this.shown.has('report') ? html`<iframe class="report" sandbox="" src=${runReportUrl(id)} title=${`Report of the run ${id}`}></iframe>` : nothing}
      ${config && this.shown.has('config')
        ? html`<p class="muted">The command line repeats the run with this configuration and the same environment variables: <code>java -jar testrunner-app.jar --config=effective-config.yml</code></p>
            ${this.texts.config === undefined ? html`<p class="muted">Loading…</p>` : html`<pre class="effective-config">${this.texts.config}</pre>`}`
        : nothing}
      ${log && this.shown.has('log') ? (this.texts.log === undefined ? html`<p class="muted">Loading…</p>` : html`<pre class="run-log">${this.texts.log}</pre>`) : nothing}`;
  }

  private async toggleFile(kind: FileKind): Promise<void> {
    const shown = new Set(this.shown);
    if (shown.has(kind)) {
      shown.delete(kind);
      this.shown = shown;
      return;
    }
    shown.add(kind);
    this.shown = shown;
    if (kind === 'report') return;
    const id = this.runId;
    this.fileFailure = undefined;
    try {
      const text = kind === 'config' ? await this.api.runEffectiveConfig(id) : await this.api.runLog(id);
      if (this.runId === id) this.texts = { ...this.texts, [kind]: text };
    } catch (e) {
      if (this.runId !== id) return;
      this.fileFailure = describeError(e);
      const again = new Set(this.shown);
      again.delete(kind);
      this.shown = again;
    }
  }

  private async cancel(): Promise<void> {
    const live = this.live;
    if (!live) return;
    this.cancelling = true;
    this.failure = undefined;
    try {
      const view = await this.api.cancelRun(live.id);
      if (this.runId !== live.id) return;
      if (isActive(view.state)) {
        this.stopping = view.state === 'stopping';
        this.setLive({ ...liveFromView(view, this.live), via: this.live?.via ?? 'events' });
      } else {
        this.stopFollowing?.();
        this.stopFollowing = undefined;
        this.setLive(liveFromView(view, this.live));
      }
    } catch (e) {
      this.failure = describeError(e);
    } finally {
      this.cancelling = false;
    }
  }
}
customElements.define('wb-run-detail', WbRunDetail);
