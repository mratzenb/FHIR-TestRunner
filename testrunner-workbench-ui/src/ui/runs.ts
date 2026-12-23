import { LitElement, css, html, nothing } from 'lit';
import { keyed } from 'lit/directives/keyed.js';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import type { RunSummary, ServerProfile, SuiteView } from '../api/types';
import { browserEventSource, type EventSourceFactory } from '../lib/follow';
import { describeError, type Failure } from '../lib/problems';
import { parseRunsRoute, runsHash } from '../lib/route';
import { formatSpan, formatStarted, isActive, outcomePill, runStatePill, type LiveRun } from '../lib/runs';
import { base, pill } from './common';
import './problem';
import './run-detail';
import './run-start';
import type { RunStarted } from './run-start';

/**
 * Running (ADR-0028 P3): start a run, follow the one that runs, read what a run did and look at the history – the folders of
 * the workspace's `runs/`, whoever made them. The run that is open is in the address (`#/runs/<id>`), so a link says which.
 */
export class WbRuns extends LitElement {
  static styles = [
    base,
    css`
      tr.open {
        background: var(--soft);
      }
      tr.open td:first-child {
        border-left: 3px solid var(--accent);
      }
    `,
  ];
  static properties = {
    api: { attribute: false },
    eventSource: { attribute: false },
    pollMillis: { type: Number },
    suites: { state: true },
    servers: { state: true },
    runs: { state: true },
    openId: { state: true },
    activeId: { state: true },
    failure: { state: true },
  };
  api: ApiClient = api;
  eventSource: EventSourceFactory | undefined = browserEventSource();
  pollMillis = 500;
  suites: SuiteView[] = [];
  servers: ServerProfile[] = [];
  runs: RunSummary[] = [];
  /** The run whose detail is open. */
  openId: string | undefined = parseRunsRoute(window.location.hash).id;
  /** The run of this page that is on its way: only one runs at a time. */
  activeId: string | undefined;
  failure: Failure | undefined;

  private readonly onHash = (): void => {
    this.openId = parseRunsRoute(window.location.hash).id;
    if (this.activeId !== this.openId) this.activeId = undefined;
  };

  connectedCallback(): void {
    super.connectedCallback();
    window.addEventListener('hashchange', this.onHash);
    this.onHash();
    void this.load();
  }

  disconnectedCallback(): void {
    super.disconnectedCallback();
    window.removeEventListener('hashchange', this.onHash);
  }

  private async load(): Promise<void> {
    try {
      [this.suites, this.servers, this.runs] = await Promise.all([this.api.listSuites(), this.api.listServers(), this.api.listRuns()]);
      this.failure = undefined;
    } catch (e) {
      this.failure = describeError(e);
    }
  }

  private async loadRuns(): Promise<void> {
    try {
      this.runs = await this.api.listRuns();
    } catch (e) {
      this.failure = describeError(e);
    }
  }

  private onStarted(event: CustomEvent<RunStarted>): void {
    const run = event.detail;
    this.activeId = isActive(run.state) ? run.id : undefined;
    this.openId = run.id;
    window.location.hash = runsHash(run.id);
    void this.loadRuns();
  }

  /** What the open run says as it goes: while it is on its way no new run may start, and when it ends the history has its result. */
  private onRunChange(event: CustomEvent<LiveRun>): void {
    const live = event.detail;
    if (live.id !== this.openId) return;
    if (isActive(live.state)) this.activeId = live.id;
    else if (this.activeId === live.id) {
      this.activeId = undefined;
      void this.loadRuns();
    }
  }

  render() {
    return html`<section>
        <h2>Runs</h2>
        <p class="muted">
          One run runs at a time. A run is a folder in <code>runs/</code> of the workspace, with its reports, its log and the configuration it ran with: the command line can repeat it with
          <code>java -jar testrunner-app.jar --config=effective-config.yml</code>.
        </p>
        <wb-problem .failure=${this.failure}></wb-problem>
        <wb-run-start .api=${this.api} .suites=${this.suites} .servers=${this.servers} .runningId=${this.activeId} @run-started=${this.onStarted}></wb-run-start>
        ${this.openId
          ? keyed(
              this.openId,
              html`<wb-run-detail .api=${this.api} .runId=${this.openId} .eventSource=${this.eventSource} .pollMillis=${this.pollMillis} @run-change=${this.onRunChange}></wb-run-detail>`,
            )
          : nothing}
        ${this.renderHistory()}
      </section>`;
  }

  private renderHistory() {
    if (this.runs.length === 0) return this.failure ? nothing : html`<p class="muted no-runs">No run yet: the folders of <code>runs/</code> are listed here, newest first.</p>`;
    return html`<h3>History</h3>
      <table class="history">
        <thead>
          <tr><th>Run</th><th>Mode</th><th>State</th><th>Outcome</th><th>Passed</th><th>Started</th><th>Took</th></tr>
        </thead>
        <tbody>
          ${this.runs.map(
            (r) => html`<tr class=${r.id === this.openId ? 'run open' : 'run'} data-id=${r.id}>
              <td class="wrap"><a class="run-link mono" href=${runsHash(r.id)}>${r.id}</a></td>
              <td class="mode">${r.mode}</td>
              <td class="state-cell">${pill(runStatePill(r.state, r.outcome))}</td>
              <td class="outcome-cell">${r.outcome ? pill(outcomePill(r.outcome)) : nothing}</td>
              <td class="passed">${r.counts.pass}/${r.counts.total}</td>
              <td class="started">${formatStarted(r.startedAt)}</td>
              <td class="took">${formatSpan(r.durationMs)}</td>
            </tr>`,
          )}
        </tbody>
      </table>`;
  }
}
customElements.define('wb-runs', WbRuns);
