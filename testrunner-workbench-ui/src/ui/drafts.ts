import { LitElement, html, nothing, type PropertyValues } from 'lit';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import type { DraftSummary } from '../api/types';
import { describeError, type Failure } from '../lib/problems';
import { authorHash } from '../lib/route';
import { base, readOnlyNote } from './common';
import './draft';
import './problem';

/**
 * The drafts (ADR-0034): what was generated or kept and is not in a suite yet. Invisible to the runner; a draft is opened,
 * checked, edited and only then saved. The one that is open is part of the address, so a finished generation can link to it.
 */
export class WbDrafts extends LitElement {
  static styles = [base];
  static properties = {
    api: { attribute: false },
    suite: { type: String },
    writable: { type: Boolean },
    selected: { type: String },
    cspNonce: { type: String },
    drafts: { state: true },
    loading: { state: true },
    failure: { state: true },
  };
  api: ApiClient = api;
  suite = '';
  /** Whether the suite is below the workspace; a draft of a suite that is not cannot be saved to it. */
  writable = true;
  /** The id of the draft that is open. */
  selected = '';
  cspNonce: string | undefined;
  drafts: DraftSummary[] = [];
  loading = false;
  failure: Failure | undefined;

  protected willUpdate(changed: PropertyValues): void {
    if (changed.has('suite') || changed.has('selected')) void this.load();
  }

  private async load(): Promise<void> {
    this.loading = true;
    try {
      this.drafts = await this.api.listDrafts(this.suite);
      this.failure = undefined;
    } catch (e) {
      this.failure = describeError(e);
    } finally {
      this.loading = false;
    }
  }

  render() {
    const mine = this.drafts;
    return html`<section>
        <h2>Drafts of ${this.suite}</h2>
        ${this.writable ? nothing : readOnlyNote()}
        <wb-problem .failure=${this.failure}></wb-problem>
        ${mine.length === 0
          ? html`<p class="muted">${this.loading ? 'Reading…' : 'No draft for this suite. A draft is what a generator made, or text that did not pass the checks and was kept.'}</p>`
          : html`<table>
              <thead><tr><th>Draft</th><th>Made by</th><th>Label</th><th>Contents</th><th>Created</th><th>State</th></tr></thead>
              <tbody>${mine.map((draft) => this.renderRow(draft))}</tbody>
            </table>`}
        <p><button @click=${() => void this.load()}>Reload</button></p>
      </section>
      ${this.selected !== ''
        ? html`<wb-draft
            .api=${this.api}
            .draftId=${this.selected}
            .suite=${this.suite}
            .writable=${this.writable}
            .cspNonce=${this.cspNonce}
            @changed=${() => void this.load()}
            @deleted=${this.onDeleted}
          ></wb-draft>`
        : nothing}`;
  }

  private renderRow(draft: DraftSummary) {
    if (draft.problem) {
      return html`<tr class="unreadable">
        <td>${draft.id}</td>
        <td colspan="3">${draft.problem}</td>
        <td class="muted">${draft.createdAt}</td>
        <td><span class="pill warn">cannot be read</span> <button class="danger" @click=${() => void this.discard(draft.id)}>Delete the draft</button></td>
      </tr>`;
    }
    const counts = [draft.testScripts > 0 ? `${draft.testScripts} TestScript${draft.testScripts === 1 ? '' : 's'}` : undefined, draft.fixtures > 0 ? `${draft.fixtures} fixture${draft.fixtures === 1 ? '' : 's'}` : undefined]
      .filter(Boolean)
      .join(', ');
    return html`<tr class=${draft.id === this.selected ? 'selected' : ''}>
      <td><a href=${authorHash(this.suite, 'drafts', draft.id)}>${draft.id}</a></td>
      <td>${draft.generator === 'manual' ? 'kept text' : draft.generator}</td>
      <td>${draft.label}</td>
      <td>${counts || html`<span class="muted">empty</span>`}</td>
      <td class="muted">${draft.createdAt}</td>
      <td>${draft.savedAt ? html`<span class="pill ok">saved ${draft.savedAt}</span>` : html`<span class="pill neutral">not saved</span>`}</td>
    </tr>`;
  }

  /** A draft that cannot be read cannot be opened either, where the others are deleted. */
  private async discard(id: string): Promise<void> {
    if (!window.confirm(`Throw the draft ${id} away? It cannot be read; its files are deleted.`)) return;
    try {
      await this.api.deleteDraft(id);
      await this.load();
    } catch (e) {
      this.failure = describeError(e);
    }
  }

  private onDeleted(): void {
    window.location.hash = authorHash(this.suite, 'drafts');
    void this.load();
  }
}
customElements.define('wb-drafts', WbDrafts);
