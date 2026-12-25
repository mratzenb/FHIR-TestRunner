import { LitElement, html, nothing, type PropertyValues } from 'lit';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import { ApiError } from '../api/client';
import type { DraftView, FixtureCheck, SavedFixture } from '../api/types';
import { editorLanguage } from '../lib/format';
import { LatestOnly, debounce } from '../lib/latest';
import { detectFormat, fixtureNameProblem, suggestFixtureName, type Format } from '../lib/names';
import { describeError, type Failure } from '../lib/problems';
import { authorHash } from '../lib/route';
import { issueMarkers, savedFixturePill } from '../lib/validation';
import { READ_ONLY_REASON, base, checked, pill, readOnlyNote, tallEditor, val, whyOff } from './common';
import type { EditorMarker, WbEditor } from './editor';
import './editor';
import './fixture-check';
import './problem';

type Expectation = 'valid' | 'invalid';

/** A fixture to edit: a file of the suite (`file`), or text that is not in the suite yet. */
export interface FixtureDoc {
  file?: string;
  text: string;
  format: Format;
  writable: boolean;
  expectation?: Expectation;
  reason?: string;
  importedName?: string;
}

/**
 * The editor of one fixture (ADR-0038): the text as it is, the check that follows the typing – a resource? valid against the
 * profiles it claims? – and what the author means it to be. A fixture meant to be invalid needs a reason and is saved as that,
 * not "fixed"; one that is invalid though meant to be valid does not enter the suite and can be kept as a draft.
 */
export class WbFixtureEdit extends LitElement {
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
    expectation: { state: true },
    reason: { state: true },
    version: { state: true },
    check: { state: true },
    checkFailure: { state: true },
    markers: { state: true },
    saving: { state: true },
    saved: { state: true },
    savedFile: { state: true },
    mark: { state: true },
    failure: { state: true },
    kept: { state: true },
  };
  api: ApiClient = api;
  suite = '';
  /** Whether the suite is below the workspace; if not, nothing is written to it. */
  writable = true;
  doc: FixtureDoc | undefined;
  existing: readonly string[] = [];
  cspNonce: string | undefined;
  text = '';
  name = '';
  replace = false;
  expectation: Expectation = 'valid';
  reason = '';
  version = '';
  check: FixtureCheck | undefined;
  checkFailure: Failure | undefined;
  markers: EditorMarker[] = [];
  saving = false;
  saved: SavedFixture | undefined;
  savedFile: string | undefined;
  mark: string | undefined;
  failure: Failure | undefined;
  kept: DraftView | undefined;

  private nameTouched = false;
  private conflict = false;
  private readonly latest = new LatestOnly();
  private readonly schedule = debounce(() => void this.runCheck(), 500);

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
    this.name = imported && fixtureNameProblem(imported) === undefined ? imported : '';
    this.nameTouched = this.name !== '';
    this.expectation = this.doc.expectation ?? 'valid';
    this.reason = this.doc.reason ?? '';
    this.version = '';
    this.replace = false;
    this.conflict = false;
    this.check = undefined;
    this.checkFailure = undefined;
    this.markers = [];
    this.saved = undefined;
    this.savedFile = undefined;
    this.mark = undefined;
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
    return this.file ? undefined : fixtureNameProblem(this.name, this.text.trim() === '' ? undefined : this.format);
  }

  private get taken(): boolean {
    return !this.file && (this.existing.includes(this.name) || this.conflict);
  }

  private get readOnly(): boolean {
    return !this.writable || this.doc?.writable === false;
  }

  private get reasonMissing(): boolean {
    return this.expectation === 'invalid' && this.reason.trim() === '';
  }

  private get canSave(): boolean {
    if (this.saving || this.readOnly || this.text.trim() === '' || this.reasonMissing) return false;
    if (this.file) return true;
    return this.name !== '' && this.nameProblem === undefined && (!this.taken || this.replace);
  }

  render() {
    if (!this.doc) return nothing;
    const file = this.file;
    return html`<section @goto-line=${this.goto}>
      <div class="row">
        <h2 class="grow">${file ? `Fixture ${file}` : 'New fixture'}</h2>
        <span class="pill">${this.format.toUpperCase()}</span>
        <button @click=${() => this.dispatchEvent(new CustomEvent('close'))}>Close</button>
      </div>
      ${this.readOnly ? readOnlyNote() : nothing} ${file ? nothing : this.renderName()}
      <wb-editor label="The fixture" .cspNonce=${this.cspNonce} .language=${editorLanguage(this.format)} .value=${this.text} .markers=${this.markers} @editor-change=${(e: CustomEvent<string>) => this.onText(e.detail)}></wb-editor>
      ${this.renderExpectation()}
      <div class="row actions">
        <select class="version" title="The FHIR version to validate as" .value=${this.version} @change=${(e: Event) => this.setVersion(val(e))}>
          <option value="">version of the suite or the newest</option>
          <option value="R4" ?selected=${this.version === 'R4'}>R4</option>
          <option value="R5" ?selected=${this.version === 'R5'}>R5</option>
        </select>
        <button class="primary save" ?disabled=${!this.canSave} title=${this.readOnly ? READ_ONLY_REASON : ''} @click=${this.save}>${this.saving ? 'Saving…' : file ? 'Save' : 'Add to the suite'}</button>
        ${file ? html`<button class="set-expectation" ?disabled=${this.readOnly || this.reasonMissing} title=${this.readOnly ? READ_ONLY_REASON : ''} @click=${this.setExpectation}>Set only the expectation</button>` : nothing}
        ${this.readOnly ? html`<button class="keep" ?disabled=${this.text.trim() === ''} @click=${this.keep}>Keep as draft</button>` : nothing} ${whyOff(!this.readOnly)}
      </div>
      ${this.nameProblem && this.name !== '' ? html`<p class="warn">${this.nameProblem}</p>` : nothing}
      ${this.taken && !this.replace && this.nameProblem === undefined ? html`<p class="warn">A file of that name is in the suite. Tick replace to overwrite it, or choose another name.</p>` : nothing}
      <wb-problem .failure=${this.failure}></wb-problem>
      ${this.failure?.kind === 'check-failed' && !this.readOnly ? html`<p><button class="keep" @click=${this.keep}>Keep as draft</button> <span class="muted">Nothing is lost and nothing enters the suite.</span></p>` : nothing}
      ${this.kept ? html`<div class="box ok kept">Kept as draft <a href=${authorHash(this.suite, 'drafts', this.kept.id)}>${this.kept.id}</a>.</div>` : nothing}
      ${this.mark ? html`<div class="box ok marked">${this.mark}</div>` : nothing} ${this.saved ? this.renderSaved(this.saved) : nothing}
      <wb-problem .failure=${this.checkFailure}></wb-problem>
      <wb-fixture-check .check=${this.check}></wb-fixture-check>
    </section>`;
  }

  private renderName() {
    return html`<label for="name">File name – &lt;ResourceType&gt;-&lt;id&gt;.json or .xml</label>
      <div class="row">
        <input id="name" class="grow mono name" ?disabled=${this.readOnly} .value=${this.name} placeholder=${suggestFixtureName(this.check, this.format) ?? 'Patient-Example.json'} @input=${(e: Event) => this.onName(val(e))} />
        ${this.taken ? html`<label class="row"><input type="checkbox" class="replace" ?disabled=${this.readOnly} .checked=${this.replace} @change=${(e: Event) => (this.replace = checked(e))} /> replace the file of that name</label>` : nothing}
      </div>`;
  }

  private renderExpectation() {
    return html`<div class="row expectation">
      <label class="row">Meant to be
        <select class="expectation-select" .value=${this.expectation} @change=${(e: Event) => this.setExpectationValue(val(e) as Expectation)}>
          <option value="valid" ?selected=${this.expectation === 'valid'}>valid</option>
          <option value="invalid" ?selected=${this.expectation === 'invalid'}>invalid (a negative example)</option>
        </select>
      </label>
      ${this.expectation === 'invalid'
        ? html`<input aria-label="Why it is meant to be invalid" class="grow reason" placeholder="Why it is meant to be invalid (required)" .value=${this.reason} @input=${(e: Event) => (this.reason = val(e))} />`
        : nothing}
    </div>
    ${this.reasonMissing ? html`<p class="warn">A fixture meant to be invalid needs the reason, so that nobody "fixes" it.</p>` : nothing}`;
  }

  private renderSaved(saved: SavedFixture) {
    return html`<div class="box saved">
      <div class="row"><strong>Saved ${saved.file}</strong>${pill(savedFixturePill(saved.check.state, saved.check.expectation))}</div>
      ${saved.check.state === 'not-validated' ? html`<p class="warn">It was written, but nothing says it is valid.</p>` : nothing}
    </div>`;
  }

  private onText(text: string): void {
    if (text === this.text) return;
    this.text = text;
    this.markers = [];
    this.saved = undefined;
    this.mark = undefined;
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

  private setVersion(version: string): void {
    this.version = version;
    this.schedule();
  }

  private setExpectationValue(expectation: Expectation): void {
    this.expectation = expectation;
    this.schedule();
  }

  private async runCheck(): Promise<void> {
    const text = this.text;
    if (text.trim() === '') {
      this.latest.cancel();
      this.check = undefined;
      this.checkFailure = undefined;
      this.markers = [];
      return;
    }
    const file = this.file ?? (this.name !== '' && fixtureNameProblem(this.name) === undefined ? this.name : undefined);
    try {
      const check = await this.latest.run(() =>
        this.api.checkFixture(this.suite, { file, text, version: this.version === '' ? undefined : this.version, expectation: this.expectation }),
      );
      if (!check || text !== this.text) return;
      this.check = check;
      this.checkFailure = undefined;
      this.markers = issueMarkers(check.validations.flatMap((v) => v.issues));
      if (!this.nameTouched && !this.file) this.name = suggestFixtureName(check, detectFormat(text)) ?? '';
    } catch (e) {
      this.check = undefined;
      this.checkFailure = describeError(e);
    }
  }

  private async save(): Promise<void> {
    const file = this.file;
    const body = {
      name: file ?? this.name,
      text: this.text,
      replace: file ? false : this.replace,
      version: this.version === '' ? undefined : this.version,
      expectation: this.expectation,
      reason: this.expectation === 'invalid' ? this.reason.trim() : undefined,
    };
    this.saving = true;
    this.failure = undefined;
    try {
      const saved = file ? await this.api.replaceFixture(this.suite, file, body) : await this.api.addFixture(this.suite, body);
      this.saved = saved;
      this.savedFile = saved.file;
      this.check = saved.check;
      this.dispatchEvent(new CustomEvent('saved', { detail: saved, bubbles: true, composed: true }));
    } catch (e) {
      this.failure = describeError(e);
      if (e instanceof ApiError && e.kind === 'conflict') this.conflict = true;
    } finally {
      this.saving = false;
    }
  }

  private async setExpectation(): Promise<void> {
    const file = this.file;
    if (!file) return;
    try {
      await this.api.setFixtureExpectation(this.suite, file, { expectation: this.expectation, reason: this.expectation === 'invalid' ? this.reason.trim() : undefined });
      this.mark = this.expectation === 'invalid' ? `${file} is marked as meant to be invalid.` : `${file} is marked as meant to be valid.`;
      this.failure = undefined;
      this.dispatchEvent(new CustomEvent('saved', { bubbles: true, composed: true }));
      this.schedule();
    } catch (e) {
      this.failure = describeError(e);
    }
  }

  private async keep(): Promise<void> {
    try {
      this.kept = await this.api.keepDraft({
        suite: this.suite,
        label: this.file ?? (this.name || 'fixture'),
        artifacts: [
          {
            kind: 'fixture',
            name: this.file ?? (this.name || undefined),
            content: this.text,
            expectation: this.expectation,
            reason: this.expectation === 'invalid' ? this.reason.trim() : undefined,
          },
        ],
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
customElements.define('wb-fixture-edit', WbFixtureEdit);
