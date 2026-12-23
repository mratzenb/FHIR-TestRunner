import { LitElement, html, nothing } from 'lit';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import type { DraftView, SavedDraft } from '../api/types';
import { describeError, type Failure } from '../lib/problems';
import { buildSavePlan, canSave, saveRequest, unconfirmedReplacements } from '../lib/save-plan';
import { validationPill } from '../lib/validation';
import { READ_ONLY_REASON, base, checked, messageList, pill, whyOff } from './common';
import './problem';

/**
 * The confirmation before a draft enters its suite (ADR-0034, ADR-0028: nothing is written without a visible step): the files
 * that will be written, fixtures first, each with its state; a name that is taken in the suite is overwritten only if its
 * "replace this file" is ticked – the ticked names go into the request, and nothing else is replaced.
 */
export class WbDraftSave extends LitElement {
  static styles = [base];
  static properties = {
    api: { attribute: false },
    draft: { attribute: false },
    writable: { type: Boolean },
    replace: { state: true },
    saving: { state: true },
    result: { state: true },
    failure: { state: true },
  };
  api: ApiClient = api;
  draft: DraftView | undefined;
  /** Whether the suite is below the workspace; if not, nothing can be saved to it. */
  writable = true;
  replace: ReadonlySet<string> = new Set();
  saving = false;
  result: SavedDraft | undefined;
  failure: Failure | undefined;

  render() {
    const draft = this.draft;
    if (!draft) return nothing;
    if (this.result) return this.renderResult(this.result);
    const plan = buildSavePlan(draft);
    const unconfirmed = unconfirmedReplacements(plan, this.replace);
    return html`<section class="save-plan">
      <h2>Save to the suite ${draft.suite}</h2>
      <p class="muted">These files are written – the fixtures first, then the TestScripts – only if all of them pass the checks. Nothing that exists is overwritten unless it is ticked.</p>
      <table>
        <thead><tr><th>File</th><th>Kind</th><th>State</th><th>In the suite</th></tr></thead>
        <tbody>
          ${plan.map(
            (file) => html`<tr class="planned">
              <td class="mono wrap">${file.name}</td>
              <td>${file.kind}</td>
              <td>${pill(validationPill(file.state))}${file.savable ? nothing : html` <span class="pill bad">cannot be saved</span>`}${messageList(file.reasons, 'bad')}</td>
              <td>
                ${file.exists
                  ? html`<label class="row"><input type="checkbox" class="replace" ?disabled=${!this.writable} .checked=${this.replace.has(file.name)} @change=${(e: Event) => this.toggle(file.name, checked(e))} /> replace this file</label>`
                  : html`<span class="muted">new file</span>`}
              </td>
            </tr>`,
          )}
        </tbody>
      </table>
      ${unconfirmed.length > 0 ? html`<p class="warn">${unconfirmed.length} file${unconfirmed.length === 1 ? '' : 's'} of the suite would be overwritten: tick "replace this file" for each, or rename the artifact in the draft.</p>` : nothing}
      <wb-problem .failure=${this.failure}></wb-problem>
      <div class="row">
        <button class="primary confirm" ?disabled=${this.saving || !this.writable || !canSave(plan, this.replace)} title=${this.writable ? '' : READ_ONLY_REASON} @click=${this.save}>${this.saving ? 'Saving…' : `Save ${plan.length} file${plan.length === 1 ? '' : 's'} to the suite`}</button>
        <button @click=${() => this.dispatchEvent(new CustomEvent('cancel'))}>Cancel</button>
        ${whyOff(this.writable)}
      </div>
    </section>`;
  }

  private renderResult(result: SavedDraft) {
    const files = [...result.files.filter((f) => f.kind === 'fixture'), ...result.files.filter((f) => f.kind !== 'fixture')];
    return html`<section class="saved-result">
      <h2>Saved to the suite ${result.draft.suite}</h2>
      <ul class="plain">
        ${files.map((f) => html`<li><span class="mono">${f.file}</span> <span class="muted">${f.kind}</span> ${f.replaced ? html`<span class="pill warn">replaced</span>` : html`<span class="pill ok">new</span>`}</li>`)}
      </ul>
      <p class="muted">The draft is kept and marked as saved${result.draft.savedAt ? ` (${result.draft.savedAt})` : ''}; delete it when it is no longer of use.</p>
      <p><button @click=${() => this.dispatchEvent(new CustomEvent('cancel'))}>Close</button></p>
    </section>`;
  }

  private toggle(name: string, on: boolean): void {
    const next = new Set(this.replace);
    if (on) next.add(name);
    else next.delete(name);
    this.replace = next;
  }

  private async save(): Promise<void> {
    const draft = this.draft;
    if (!draft) return;
    this.saving = true;
    this.failure = undefined;
    try {
      const result = await this.api.saveDraft(draft.id, saveRequest(buildSavePlan(draft), this.replace));
      this.result = result;
      this.dispatchEvent(new CustomEvent<SavedDraft>('saved', { detail: result, bubbles: true, composed: true }));
    } catch (e) {
      this.failure = describeError(e);
    } finally {
      this.saving = false;
    }
  }
}
customElements.define('wb-draft-save', WbDraftSave);
