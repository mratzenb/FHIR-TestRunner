import { LitElement, html, nothing } from 'lit';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import type { StartGeneration } from '../api/types';
import { browserEventSource, followGeneration, runFromView, type EventSourceFactory, type RunState } from '../lib/follow';
import { describeError, type Failure } from '../lib/problems';
import { authorHash } from '../lib/route';
import type { Pill } from '../lib/validation';
import { base, pill } from './common';
import './problem';

const STATUS: Record<RunState['status'], Pill> = {
  running: { tone: 'neutral', label: 'running' },
  finished: { tone: 'ok', label: 'finished' },
  failed: { tone: 'bad', label: 'failed' },
  cancelled: { tone: 'warn', label: 'cancelled' },
};

/**
 * Starts a generation and follows it to its end: progress, a Cancel while it runs, and the link to the draft that holds the
 * result when it has finished. It follows by server-sent events and polls where there are none. Nothing a generation makes
 * is in the suite: the draft is where the author looks at it (ADR-0037).
 */
export class WbGenerationRun extends LitElement {
  static styles = [base];
  static properties = {
    api: { attribute: false },
    suite: { type: String },
    eventSource: { attribute: false },
    pollMillis: { type: Number },
    run: { state: true },
    starting: { state: true },
    failure: { state: true },
  };
  api: ApiClient = api;
  suite = '';
  eventSource: EventSourceFactory | undefined = browserEventSource();
  pollMillis = 500;
  run: RunState | undefined;
  starting = false;
  failure: Failure | undefined;

  private stopFollowing: (() => void) | undefined;

  disconnectedCallback(): void {
    super.disconnectedCallback();
    this.stopFollowing?.();
    this.stopFollowing = undefined;
  }

  /** Whether a generation is on its way. */
  get running(): boolean {
    return this.starting || this.run?.status === 'running';
  }

  async start(request: StartGeneration): Promise<void> {
    this.stopFollowing?.();
    this.stopFollowing = undefined;
    this.failure = undefined;
    this.starting = true;
    this.setRun(undefined);
    try {
      const view = await this.api.startGeneration(request);
      this.setRun(runFromView(view, 'events'));
      this.stopFollowing = followGeneration(
        view.id,
        {
          onChange: (run) => this.setRun(run),
          onError: (e) => (this.failure = describeError(e)),
        },
        { api: this.api, eventSource: this.eventSource, pollMillis: this.pollMillis },
      );
    } catch (e) {
      this.failure = describeError(e);
    } finally {
      this.starting = false;
    }
  }

  private setRun(run: RunState | undefined): void {
    this.run = run;
    this.dispatchEvent(new CustomEvent<RunState | undefined>('run-change', { detail: run, bubbles: true, composed: true }));
  }

  render() {
    const run = this.run;
    return html`<wb-problem .failure=${this.failure}></wb-problem>
      ${run ? this.renderRun(run) : this.starting ? html`<p class="muted">Starting…</p>` : nothing}`;
  }

  private renderRun(run: RunState) {
    return html`<div class="box generation">
      <div class="row">
        <strong>Generation ${run.id}</strong>${pill(STATUS[run.status])}
        ${run.via === 'polling' ? html`<span class="muted">following by polling</span>` : nothing}
        ${run.status === 'running' ? html`<button class="cancel" @click=${this.cancel}>Cancel</button>` : nothing}
      </div>
      ${run.fraction !== undefined ? html`<progress max="1" .value=${run.fraction}></progress>` : nothing}
      <ul class="plain progress">${run.messages.map((message) => html`<li>${message}</li>`)}</ul>
      ${run.status === 'finished' && run.draftId
        ? html`<p class="ok">It is a draft: <a class="draft-link" href=${authorHash(this.suite, 'drafts', run.draftId)}>open draft ${run.draftId}</a>. Nothing is in the suite until it is saved there.</p>`
        : nothing}
      ${run.status === 'failed' ? html`<p class="bad">${run.error ?? 'The generation failed.'}</p>` : nothing}
      ${run.status === 'cancelled' ? html`<p class="warn">It was cancelled; nothing was made.</p>` : nothing}
    </div>`;
  }

  private async cancel(): Promise<void> {
    const run = this.run;
    if (!run) return;
    try {
      this.setRun(runFromView(await this.api.cancelGeneration(run.id), run.via));
    } catch (e) {
      this.failure = describeError(e);
    }
  }
}
customElements.define('wb-generation-run', WbGenerationRun);
