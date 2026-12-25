import { LitElement, html, nothing, type PropertyValues } from 'lit';
import { live } from 'lit/directives/live.js';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import type { ArtifactView, DraftView, SavedDraft } from '../api/types';
import { editorLanguage } from '../lib/format';
import { describeError, type Failure } from '../lib/problems';
import { authorHash } from '../lib/route';
import { issueMarkers } from '../lib/validation';
import { READ_ONLY_REASON, base, messageList, pill, tallEditor, val, whyOff } from './common';
import './check-panel';
import './draft-save';
import type { EditorMarker, WbEditor } from './editor';
import './editor';
import './fixture-check';
import './problem';
import './validation';

interface Expectation {
  expectation: 'valid' | 'invalid';
  reason: string;
}

function without<T>(record: Record<string, T>, key: string): Record<string, T> {
  return Object.fromEntries(Object.entries(record).filter(([k]) => k !== key));
}

/**
 * One draft (ADR-0034, ADR-0037): where it came from – the generator, its version, the options and the seed, what it skipped or
 * assumed – and each artifact with the state it has for the gates, editable, until the author saves the whole result to the suite.
 */
export class WbDraft extends LitElement {
  static styles = [base, tallEditor];
  static properties = {
    api: { attribute: false },
    draftId: { type: String },
    suite: { type: String },
    writable: { type: Boolean },
    cspNonce: { type: String },
    draft: { state: true },
    texts: { state: true },
    expectations: { state: true },
    editing: { state: true },
    saving: { state: true },
    busy: { state: true },
    failure: { state: true },
  };
  api: ApiClient = api;
  draftId = '';
  suite = '';
  /** Whether the suite is below the workspace; if not, the draft cannot be saved to it. */
  writable = true;
  cspNonce: string | undefined;
  draft: DraftView | undefined;
  /** Text the author changed and has not applied yet, by artifact. */
  texts: Record<string, string> = {};
  expectations: Record<string, Expectation> = {};
  editing: ReadonlySet<string> = new Set();
  saving = false;
  busy = false;
  failure: Failure | undefined;

  private readonly markerCache = new WeakMap<ArtifactView, EditorMarker[]>();

  protected willUpdate(changed: PropertyValues): void {
    if (changed.has('draftId')) {
      this.draft = undefined;
      this.saving = false;
      this.texts = {};
      this.expectations = {};
      this.editing = new Set();
      if (this.draftId !== '') void this.load(false);
    }
  }

  private async load(validate: boolean): Promise<void> {
    this.busy = true;
    try {
      this.draft = await this.api.getDraft(this.draftId, validate);
      this.failure = undefined;
    } catch (e) {
      this.failure = describeError(e);
    } finally {
      this.busy = false;
    }
  }

  render() {
    const draft = this.draft;
    if (!draft) return html`<section><wb-problem .failure=${this.failure}></wb-problem>${this.busy ? html`<p class="muted">Reading the draft…</p>` : nothing}</section>`;
    return html`<section class="draft">
        <div class="row">
          <h2 class="grow">Draft ${draft.id}: ${draft.label}</h2>
          ${draft.savedAt ? html`<span class="pill ok" title=${draft.savedFiles.join(', ')}>saved ${draft.savedAt}</span>` : html`<span class="pill neutral">not saved</span>`}
        </div>
        ${this.suite !== '' && draft.suite !== this.suite ? html`<div class="box warn">This draft is for the suite <a href=${authorHash(draft.suite, 'drafts', draft.id)}>${draft.suite}</a>, not ${this.suite}.</div>` : nothing}
        ${this.renderProvenance(draft)}
        <wb-problem .failure=${this.failure}></wb-problem>
        <div class="row">
          <button class="validate" ?disabled=${this.busy} @click=${() => void this.load(true)}>${this.busy ? 'Reading…' : 'Validate'}</button>
          <button class="primary save-to-suite" ?disabled=${draft.artifacts.length === 0 || !this.writable} title=${this.writable ? '' : READ_ONLY_REASON} @click=${() => (this.saving = true)}>Save to suite…</button>
          <button class="danger" @click=${this.deleteDraft}>Delete the draft</button>
          ${whyOff(this.writable)}
        </div>
        <p class="muted">Validate asks a validator about each artifact, which takes as long as the validator does. Until then the artifacts are not validated.</p>
      </section>
      ${this.saving ? html`<wb-draft-save .api=${this.api} .draft=${draft} .writable=${this.writable} @saved=${this.onSaved} @cancel=${() => (this.saving = false)}></wb-draft-save>` : nothing}
      ${draft.artifacts.map((artifact) => this.renderArtifact(artifact))}`;
  }

  private renderProvenance(draft: DraftView) {
    const options = Object.entries(draft.options);
    return html`<table class="provenance">
      <tbody>
        <tr><th>Generator</th><td>${draft.generator === 'manual' ? 'kept text (written or pasted by hand)' : `${draft.generator} ${draft.generatorVersion}`}</td></tr>
        <tr><th>FHIR version</th><td>${draft.version}</td></tr>
        <tr><th>Target</th><td>${draft.target}</td></tr>
        <tr><th>Created</th><td>${draft.createdAt}${draft.seed !== undefined ? html` · seed ${draft.seed}` : nothing}</td></tr>
        ${options.length > 0 ? html`<tr><th>Options</th><td class="mono">${options.map(([key, value]) => html`<div>${key}: ${value}</div>`)}</td></tr>` : nothing}
        ${draft.notes.length > 0 ? html`<tr><th>Notes</th><td>${messageList(draft.notes)}<div class="muted">What the generator skipped, assumed or invented.</div></td></tr>` : nothing}
        ${draft.savedFiles.length > 0 ? html`<tr><th>Saved as</th><td class="mono">${draft.savedFiles.join(', ')}</td></tr>` : nothing}
      </tbody>
    </table>`;
  }

  private renderArtifact(artifact: ArtifactView) {
    const open = this.editing.has(artifact.id);
    const text = this.texts[artifact.id];
    const changed = text !== undefined && text !== artifact.content;
    return html`<section class="artifact" @goto-line=${(e: CustomEvent<{ line: number; col?: number }>) => void this.goto(e, artifact.id)}>
      <div class="row">
        <span class="pill">${artifact.kind}</span>
        <input class="grow mono name" title="The name of the file; a change is kept in the draft" .value=${live(artifact.name)} @change=${(e: Event) => void this.changeArtifact(artifact, { name: val(e).trim() })} />
        ${pill(artifact.savable ? { tone: 'ok', label: 'can be saved' } : { tone: 'bad', label: 'cannot be saved' })}
        ${artifact.exists ? html`<span class="pill warn" title="A file of this name is in the suite">exists in the suite</span>` : nothing}
      </div>
      ${artifact.nameNote ? html`<div class="muted name-note">${artifact.nameNote}</div>` : nothing}
      ${artifact.reasons.length > 0 ? html`<div class="bad reasons"><strong>Why not</strong>${messageList(artifact.reasons)}</div>` : nothing}
      ${artifact.notes.length > 0 ? html`<ul class="plain neutral">${artifact.notes.map((note) => html`<li>ℹ ${note}</li>`)}</ul>` : nothing}
      ${artifact.kind === 'fixture' ? this.renderExpectation(artifact) : nothing}
      <wb-check-panel .check=${artifact.check}></wb-check-panel>
      <wb-fixture-check .check=${artifact.fixture}></wb-fixture-check>
      <wb-validation .view=${artifact.validation}></wb-validation>
      <div class="row">
        <button class="toggle-editor" @click=${() => this.toggleEditor(artifact.id)}>${open ? 'Hide the text' : 'Show and edit the text'}</button>
        ${changed ? html`<button class="primary apply" @click=${() => void this.changeArtifact(artifact, { content: text })}>Apply the changes to the draft</button>` : nothing}
      </div>
      ${open
        ? html`<wb-editor
            label=${`The text of ${artifact.name}`}
            .cspNonce=${this.cspNonce}
            .language=${editorLanguage(artifact.format)}
            .value=${text ?? artifact.content}
            .markers=${changed ? [] : this.markers(artifact)}
            @editor-change=${(e: CustomEvent<string>) => (this.texts = { ...this.texts, [artifact.id]: e.detail })}
          ></wb-editor>`
        : nothing}
    </section>`;
  }

  private renderExpectation(artifact: ArtifactView) {
    const now = this.expectations[artifact.id] ?? { expectation: artifact.expectation, reason: artifact.reason ?? '' };
    const set = (change: Partial<Expectation>): void => {
      this.expectations = { ...this.expectations, [artifact.id]: { ...(this.expectations[artifact.id] ?? now), ...change } };
    };
    const differs = now.expectation !== artifact.expectation || now.reason !== (artifact.reason ?? '');
    return html`<div class="row expectation">
      <label class="row">Meant to be
        <select .value=${now.expectation} @change=${(e: Event) => set({ expectation: val(e) as Expectation['expectation'] })}>
          <option value="valid" ?selected=${now.expectation === 'valid'}>valid</option>
          <option value="invalid" ?selected=${now.expectation === 'invalid'}>invalid (a negative example)</option>
        </select>
      </label>
      ${now.expectation === 'invalid' ? html`<input aria-label="Why it is meant to be invalid" class="grow reason" placeholder="Why (required)" .value=${now.reason} @input=${(e: Event) => set({ reason: val(e) })} />` : nothing}
      ${differs
        ? html`<button class="apply-expectation" ?disabled=${now.expectation === 'invalid' && now.reason.trim() === ''} @click=${() => void this.changeArtifact(artifact, { expectation: now.expectation, reason: now.expectation === 'invalid' ? now.reason.trim() : undefined })}>Apply</button>`
        : nothing}
    </div>`;
  }

  private markers(artifact: ArtifactView): EditorMarker[] {
    let markers = this.markerCache.get(artifact);
    if (!markers) {
      markers = issueMarkers([...(artifact.validation?.issues ?? []), ...(artifact.fixture?.validations ?? []).flatMap((v) => v.issues)]);
      this.markerCache.set(artifact, markers);
    }
    return markers;
  }

  private toggleEditor(id: string): void {
    const next = new Set(this.editing);
    if (!next.delete(id)) next.add(id);
    this.editing = next;
  }

  private async goto(event: CustomEvent<{ line: number; col?: number }>, id: string): Promise<void> {
    const card = event.currentTarget as HTMLElement;
    const { line, col } = event.detail;
    if (!this.editing.has(id)) {
      this.toggleEditor(id);
      await this.updateComplete;
    }
    const editor = card.querySelector('wb-editor') as WbEditor | null;
    await editor?.updateComplete;
    editor?.reveal?.(line, col);
  }

  private async changeArtifact(artifact: ArtifactView, change: { name?: string; content?: string; expectation?: 'valid' | 'invalid'; reason?: string }): Promise<void> {
    if (!this.draft || (change.name !== undefined && (change.name === '' || change.name === artifact.name))) return;
    try {
      this.draft = await this.api.updateDraftArtifact(this.draft.id, artifact.id, change);
      this.texts = without(this.texts, artifact.id);
      this.expectations = without(this.expectations, artifact.id);
      this.failure = undefined;
    } catch (e) {
      this.failure = describeError(e);
      // a name that was refused goes back to the one the draft keeps
      this.requestUpdate();
    }
  }

  private onSaved(event: CustomEvent<SavedDraft>): void {
    this.draft = event.detail.draft;
    this.dispatchEvent(new CustomEvent('changed', { bubbles: true, composed: true }));
  }

  private async deleteDraft(): Promise<void> {
    const draft = this.draft;
    if (!draft || !window.confirm(`Throw the draft ${draft.id} away? What it was saved as stays in the suite.`)) return;
    try {
      await this.api.deleteDraft(draft.id);
      this.dispatchEvent(new CustomEvent('deleted', { bubbles: true, composed: true }));
    } catch (e) {
      this.failure = describeError(e);
    }
  }
}
customElements.define('wb-draft', WbDraft);
