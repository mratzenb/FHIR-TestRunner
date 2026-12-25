import { LitElement, html, nothing, type PropertyValues } from 'lit';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import { ApiError } from '../api/client';
import type { CheckedTestScript, DraftView, SavedTestScript, ValidationView, ValidatorView } from '../api/types';
import { editorLanguage } from '../lib/format';
import { LatestOnly, debounce } from '../lib/latest';
import { detectFormat, suggestTestScriptName, testScriptNameProblem, type Format } from '../lib/names';
import { describeError, type Failure } from '../lib/problems';
import { authorHash } from '../lib/route';
import { issueMarkers, savedPill } from '../lib/validation';
import { READ_ONLY_REASON, base, checked, pill, readOnlyNote, tallEditor, val, whyOff } from './common';
import './check-panel';
import type { EditorMarker, WbEditor } from './editor';
import './editor';
import './problem';
import './structure';
import './validation';

/** A TestScript to edit: one of the suite (`file`), or text that is not in the suite yet. */
export interface TestScriptDoc {
  file?: string;
  text: string;
  format: Format;
  writable: boolean;
  /** The name of the file it was imported from. */
  importedName?: string;
}

/**
 * The editor of one TestScript (ADR-0034): the text as it is, a problems panel that follows the typing, validation on
 * request with its issues marked in the text, and a save that runs the same gates as everything that enters a suite. A text
 * that does not pass can be kept as a draft; nothing is lost and nothing enters the suite.
 */
export class WbTestScriptEdit extends LitElement {
  static styles = [base, tallEditor];
  static properties = {
    api: { attribute: false },
    suite: { type: String },
    writable: { type: Boolean },
    doc: { attribute: false },
    existing: { attribute: false },
    cspNonce: { type: String },
    text: { state: true },
    name: { state: true },
    replace: { state: true },
    check: { state: true },
    checkFailure: { state: true },
    validation: { state: true },
    validators: { state: true },
    validatorId: { state: true },
    markers: { state: true },
    validating: { state: true },
    saving: { state: true },
    saved: { state: true },
    savedFile: { state: true },
    failure: { state: true },
    kept: { state: true },
    mode: { state: true },
  };
  api: ApiClient = api;
  suite = '';
  /** Whether the suite is below the workspace; if not, nothing is written to it. */
  writable = true;
  doc: TestScriptDoc | undefined;
  /** The files of the suite, to know whether a name is taken. */
  existing: readonly string[] = [];
  cspNonce: string | undefined;
  text = '';
  name = '';
  replace = false;
  check: CheckedTestScript | undefined;
  checkFailure: Failure | undefined;
  validation: ValidationView | undefined;
  validators: ValidatorView[] = [];
  validatorId = '';
  markers: EditorMarker[] = [];
  validating = false;
  saving = false;
  saved: SavedTestScript | undefined;
  savedFile: string | undefined;
  failure: Failure | undefined;
  kept: DraftView | undefined;
  /** The TestScript as text, or as its parts (the structured editor, ADR-0034 P4); both change the same text. */
  mode: 'text' | 'structure' = 'text';

  private nameTouched = false;
  private conflict = false;
  private readonly latest = new LatestOnly();
  private readonly schedule = debounce(() => void this.runCheck(), 500);

  connectedCallback(): void {
    super.connectedCallback();
    void this.loadValidators();
  }

  private async loadValidators(): Promise<void> {
    try {
      this.validators = await this.api.listValidators();
    } catch {
      // the choice of a validator is optional: without the list the one that fits is used
    }
  }

  disconnectedCallback(): void {
    super.disconnectedCallback();
    this.schedule.cancel();
    this.latest.cancel();
  }

  protected willUpdate(changed: PropertyValues): void {
    if (!changed.has('doc') || !this.doc) return;
    this.schedule.cancel();
    this.latest.cancel();
    const imported = this.doc.importedName;
    this.text = this.doc.text;
    this.name = imported && testScriptNameProblem(imported) === undefined ? imported : '';
    this.nameTouched = this.name !== '';
    this.replace = false;
    this.conflict = false;
    this.check = undefined;
    this.checkFailure = undefined;
    this.validation = undefined;
    this.markers = [];
    this.saved = undefined;
    this.savedFile = undefined;
    this.failure = undefined;
    this.kept = undefined;
    void this.runCheck();
  }

  private get file(): string | undefined {
    return this.doc?.file ?? this.savedFile;
  }

  private get format(): Format {
    return this.text.trim() === '' ? (this.doc?.format ?? 'json') : detectFormat(this.text);
  }

  private get nameProblem(): string | undefined {
    return this.file ? undefined : testScriptNameProblem(this.name, this.text.trim() === '' ? undefined : this.format);
  }

  private get taken(): boolean {
    return !this.file && (this.existing.includes(this.name) || this.conflict);
  }

  private get readOnly(): boolean {
    return !this.writable || this.doc?.writable === false;
  }

  render() {
    if (!this.doc) return nothing;
    const file = this.file;
    return html`<section @goto-line=${this.goto}>
      <div class="row">
        <h2 class="grow">${file ? `TestScript ${file}` : 'New TestScript'}</h2>
        <span class="pill">${this.format.toUpperCase()}</span>
        <button @click=${() => this.dispatchEvent(new CustomEvent('close'))}>Close</button>
      </div>
      ${this.readOnly ? readOnlyNote() : nothing} ${file ? nothing : this.renderName()}
      <div class="row modes" role="tablist">
        <button class="mode-text ${this.mode === 'text' ? 'primary' : ''}" role="tab" aria-selected=${this.mode === 'text'} @click=${() => (this.mode = 'text')}>Text</button>
        <button class="mode-structure ${this.mode === 'structure' ? 'primary' : ''}" role="tab" aria-selected=${this.mode === 'structure'} @click=${() => (this.mode = 'structure')}>Operations and assertions</button>
      </div>
      ${this.mode === 'text'
        ? html`<wb-editor
            label="The TestScript"
            .cspNonce=${this.cspNonce}
            .language=${editorLanguage(this.format)}
            .value=${this.text}
            .markers=${this.markers}
            @editor-change=${(e: CustomEvent<string>) => this.onText(e.detail)}
          ></wb-editor>`
        : html`<wb-structure .api=${this.api} .suite=${this.suite} .text=${this.text} @structure-change=${(e: CustomEvent<string>) => this.onText(e.detail)}></wb-structure>`}
      <div class="row actions">
        <select title="The validator" .value=${this.validatorId} @change=${(e: Event) => (this.validatorId = val(e))}>
          <option value="">the validator that fits (by version and IGs)</option>
          ${this.validators.map((v) => html`<option value=${v.id} ?selected=${v.id === this.validatorId}>${v.name}</option>`)}
        </select>
        <button class="validate" ?disabled=${this.validating || this.text.trim() === ''} @click=${this.validate}>${this.validating ? 'Validating…' : 'Validate'}</button>
        <button class="primary save" ?disabled=${!this.canSave} title=${this.readOnly ? READ_ONLY_REASON : ''} @click=${this.save}>${this.saving ? 'Saving…' : file ? 'Save' : 'Add to the suite'}</button>
        ${this.readOnly ? html`<button class="keep" ?disabled=${this.text.trim() === ''} @click=${this.keep}>Keep as draft</button>` : nothing} ${whyOff(!this.readOnly)}
      </div>
      ${this.saveHint()}
      <wb-problem .failure=${this.failure}></wb-problem>
      ${this.failure?.kind === 'check-failed' && !this.readOnly ? html`<p><button class="keep" @click=${this.keep}>Keep as draft</button> <span class="muted">Nothing is lost and nothing enters the suite.</span></p>` : nothing}
      ${this.kept ? html`<div class="box ok kept">Kept as draft <a href=${authorHash(this.suite, 'drafts', this.kept.id)}>${this.kept.id}</a>.</div>` : nothing}
      ${this.saved ? this.renderSaved(this.saved) : nothing}
      <wb-validation .view=${this.validation}></wb-validation>
      <wb-problem .failure=${this.checkFailure}></wb-problem>
      <wb-check-panel .check=${this.check}></wb-check-panel>
    </section>`;
  }

  private renderName() {
    const exists = this.taken;
    return html`<div class="row">
      <label class="grow" for="name">File name – TestScript-&lt;name&gt;.json or .xml</label>
    </div>
    <div class="row">
      <input id="name" class="grow mono name" ?disabled=${this.readOnly} .value=${this.name} placeholder=${suggestTestScriptName(this.check?.suggestedName, this.format)} @input=${(e: Event) => this.onName(val(e))} />
      ${exists
        ? html`<label class="row"><input type="checkbox" class="replace" ?disabled=${this.readOnly} .checked=${this.replace} @change=${(e: Event) => (this.replace = checked(e))} /> replace the file of that name</label>`
        : nothing}
    </div>
    ${this.nameProblem && this.name !== '' ? html`<p class="warn">${this.nameProblem}</p>` : nothing}`;
  }

  private saveHint() {
    if (this.nameProblem && this.name !== '') return nothing;
    if (this.taken && !this.replace) return html`<p class="warn">A file of that name is in the suite. Tick replace to overwrite it, or choose another name.</p>`;
    return nothing;
  }

  private renderSaved(saved: SavedTestScript) {
    const state = savedPill(saved.validation.state);
    return html`<div class="box saved">
      <div class="row"><strong>Saved ${saved.file}</strong>${pill(state)}</div>
      ${saved.validation.state === 'not-validated' ? html`<p class="warn">It was written, but nothing says it is valid${saved.validation.reason ? `: ${saved.validation.reason}` : ''}.</p>` : nothing}
    </div>`;
  }

  private get canSave(): boolean {
    if (this.saving || this.readOnly || this.text.trim() === '') return false;
    if (this.file) return true;
    return this.name !== '' && this.nameProblem === undefined && (!this.taken || this.replace);
  }

  private onText(text: string): void {
    if (text === this.text) return;
    this.text = text;
    // what validation or a save said was about the text before
    this.validation = undefined;
    this.markers = [];
    this.saved = undefined;
    this.failure = undefined;
    this.kept = undefined;
    this.schedule();
  }

  private onName(name: string): void {
    this.name = name;
    this.nameTouched = true;
    this.replace = false;
    this.schedule();
  }

  private async runCheck(): Promise<void> {
    const text = this.text;
    if (text.trim() === '') {
      this.latest.cancel();
      this.check = undefined;
      this.checkFailure = undefined;
      return;
    }
    const file = this.file ?? (this.name !== '' && testScriptNameProblem(this.name) === undefined ? this.name : undefined);
    try {
      const check = await this.latest.run(() => this.api.checkTestScript(this.suite, { text, file }));
      if (!check || text !== this.text) return;
      this.check = check;
      this.checkFailure = undefined;
      if (!this.nameTouched && !this.file) this.name = suggestTestScriptName(check.suggestedName, detectFormat(text));
    } catch (e) {
      this.check = undefined;
      this.checkFailure = describeError(e);
    }
  }

  private async validate(): Promise<void> {
    const text = this.text;
    this.validating = true;
    try {
      const view = await this.api.validateTestScript(this.suite, { text, file: this.file, validatorId: this.validatorId === '' ? undefined : this.validatorId });
      if (text !== this.text) return;
      this.validation = view;
      this.markers = issueMarkers(view.issues);
      this.failure = undefined;
    } catch (e) {
      this.failure = describeError(e);
    } finally {
      this.validating = false;
    }
  }

  private async save(): Promise<void> {
    const file = this.file;
    const body = { name: file ?? this.name, text: this.text, replace: file ? false : this.replace };
    this.saving = true;
    this.failure = undefined;
    try {
      const saved = file ? await this.api.replaceTestScript(this.suite, file, body) : await this.api.addTestScript(this.suite, body);
      this.saved = saved;
      this.savedFile = saved.file;
      this.validation = saved.validation;
      this.markers = issueMarkers(saved.validation.issues);
      this.check = saved.check;
      this.dispatchEvent(new CustomEvent('saved', { detail: saved, bubbles: true, composed: true }));
    } catch (e) {
      this.failure = describeError(e);
      if (e instanceof ApiError && e.kind === 'conflict') this.conflict = true;
    } finally {
      this.saving = false;
    }
  }

  private async keep(): Promise<void> {
    try {
      this.kept = await this.api.keepDraft({
        suite: this.suite,
        label: this.file ?? (this.name || 'TestScript'),
        artifacts: [{ kind: 'testscript', name: this.file ?? (this.name || undefined), content: this.text }],
      });
    } catch (e) {
      this.failure = describeError(e);
    }
  }

  private goto(event: CustomEvent<{ line: number; col?: number }>): void {
    const { line, col } = event.detail;
    this.markers = this.markers.map((marker) => ({ ...marker, active: marker.line === line }));
    (this.renderRoot.querySelector('wb-editor') as WbEditor | null)?.reveal?.(line, col);
  }
}
customElements.define('wb-testscript-edit', WbTestScriptEdit);
