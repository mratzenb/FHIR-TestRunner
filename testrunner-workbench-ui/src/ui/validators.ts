import { LitElement, html, nothing } from 'lit';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import type { ValidatorCheck, ValidatorView } from '../api/types';
import { describeError, type Failure } from '../lib/problems';
import { describeVersionCheck, validationPill } from '../lib/validation';
import { emptyValidatorForm, validatorProfile, type ValidatorForm } from '../lib/validators';
import { base, checked, messageList, pill, val } from './common';
import './problem';

function toForm(v: ValidatorView): ValidatorForm {
  return { id: v.id, name: v.name, fhirVersion: v.fhirVersion ?? 'R4', url: v.url ?? '', igs: v.igs.join('\n'), allowRemote: v.allowRemote, note: v.note ?? '' };
}

/**
 * The validators (ADR-0035): the managed one, which comes from the settings, and the ones already running that are attached.
 * <em>Check</em> is the negative control: a valid TestScript must come back valid and an invalid one invalid, for each version –
 * a validator that says valid to the invalid one validates nothing.
 */
export class WbValidators extends LitElement {
  static styles = [base];
  static properties = {
    api: { attribute: false },
    validators: { state: true },
    form: { state: true },
    checks: { state: true },
    checking: { state: true },
    failure: { state: true },
  };
  api: ApiClient = api;
  validators: ValidatorView[] = [];
  form: ValidatorForm | undefined;
  checks: Record<string, ValidatorCheck> = {};
  checking: string | undefined;
  failure: Failure | undefined;

  connectedCallback(): void {
    super.connectedCallback();
    void this.load();
  }

  private async load(): Promise<void> {
    try {
      this.validators = await this.api.listValidators();
    } catch (e) {
      this.failure = describeError(e);
    }
  }

  render() {
    return html`<section>
        <h2>Validators</h2>
        <p class="muted">
          A TestScript or a fixture is validated by a HL7 validator. The managed one starts when the settings configure it; one that is already running can be attached here – the workbench never starts or stops it.
          Checking the managed validator starts one for each FHIR version, which takes a while.
        </p>
        <wb-problem .failure=${this.failure}></wb-problem>
        ${this.validators.length === 0
          ? html`<p class="muted">No validator: nothing can be validated, and every state is "not validated" until there is one.</p>`
          : html`<table>
              <thead><tr><th>Name</th><th>Kind</th><th>FHIR</th><th>URL</th><th>IGs it declares</th><th>Problems</th><th></th></tr></thead>
              <tbody>${this.validators.map((v) => this.renderRow(v))}</tbody>
            </table>`}
        <p><button class="primary" @click=${() => (this.form = emptyValidatorForm())}>Attach a validator</button></p>
      </section>
      ${this.form ? this.renderForm(this.form) : nothing} ${Object.values(this.checks).map((check) => this.renderCheck(check))}`;
  }

  private renderRow(v: ValidatorView) {
    return html`<tr>
      <td>${v.name}<div class="muted mono">${v.id}</div>${v.note ? html`<div class="muted">${v.note}</div>` : nothing}</td>
      <td>
        ${v.builtIn ? html`<span class="pill neutral">managed – from the settings</span>` : html`<span class="pill">attached</span>`}
        ${v.allowRemote ? html`<span class="pill warn" title="What is validated is sent to the URL">may be remote</span>` : nothing}
      </td>
      <td>${v.fhirVersion ?? html`<span class="muted">any</span>`}</td>
      <td class="mono wrap">${v.url ?? ''}</td>
      <td class="mono wrap">${v.igs.length === 0 ? html`<span class="muted">none</span>` : v.igs.join(', ')}</td>
      <td>${v.problems.length === 0 ? html`<span class="muted">none</span>` : messageList(v.problems, 'bad')}</td>
      <td>
        <div class="row">
          <button ?disabled=${this.checking === v.id} @click=${() => this.check(v.id)}>${this.checking === v.id ? 'Checking…' : 'Check'}</button>
          ${v.builtIn ? nothing : html`<button @click=${() => (this.form = toForm(v))}>Edit</button><button class="danger" @click=${() => this.deleteEntry(v)}>Delete</button>`}
        </div>
      </td>
    </tr>`;
  }

  private renderForm(f: ValidatorForm) {
    const set = (change: Partial<ValidatorForm>): void => {
      this.form = { ...(this.form ?? f), ...change };
    };
    const isNew = f.id === '';
    return html`<form @submit=${(e: Event) => e.preventDefault()}>
      <h2>${isNew ? 'Attach a validator' : `Validator ${f.id}`}</h2>
      <label for="name">Name</label><input id="name" class="wide" .value=${f.name} @input=${(e: Event) => set({ name: val(e) })} />
      <label for="fhir-version">FHIR version it was started for</label>
      <select id="fhir-version" .value=${f.fhirVersion} @change=${(e: Event) => set({ fhirVersion: val(e) })}>
        ${['R4', 'R5'].map((v) => html`<option ?selected=${v === f.fhirVersion}>${v}</option>`)}
      </select>
      <label for="url">URL of the running validator</label>
      <input id="url" class="wide mono" placeholder="http://localhost:8082" .value=${f.url} @input=${(e: Event) => set({ url: val(e) })} />
      <label for="igs">IGs it was started with, one per line – it is used only for suites whose IGs it declares</label>
      <textarea id="igs" class="wide mono" rows="3" .value=${f.igs} @input=${(e: Event) => set({ igs: val(e) })}></textarea>
      <label class="row">
        <input type="checkbox" class="allow-remote" .checked=${f.allowRemote} @change=${(e: Event) => set({ allowRemote: checked(e) })} />
        The URL may name another machine
      </label>
      ${f.allowRemote
        ? html`<div class="box warn remote-warning" role="alert">
            <strong>What is validated is sent there.</strong> TestScripts and fixtures – possibly with patient data – leave this machine for that URL. Allow it only for a validator you trust.
          </div>`
        : nothing}
      <label for="note">Note</label><input id="note" class="wide" .value=${f.note} @input=${(e: Event) => set({ note: val(e) })} />
      <p class="row"><button class="primary" @click=${this.save}>Save</button><button @click=${() => (this.form = undefined)}>Cancel</button></p>
    </form>`;
  }

  private renderCheck(check: ValidatorCheck) {
    const verdicts = check.versions.map((vc) => ({ vc, ...describeVersionCheck(vc) }));
    const ready = check.ready && verdicts.every((v) => v.ready);
    return html`<section class="control">
      <h2>Check of ${check.id}</h2>
      <p>
        <span class="pill ${ready ? 'ok' : 'bad'} readiness">${ready ? 'READY' : 'NOT READY'}</span>
        <span class="muted">${ready ? 'It found the valid TestScript valid and the invalid one invalid, for each version.' : 'Do not rely on what it says.'}</span>
      </p>
      ${messageList(check.problems, 'bad')}
      ${verdicts.length === 0 ? html`<p class="muted">It was not tried on any version.</p>` : nothing}
      ${verdicts.map(
        ({ vc, ready: versionReady, notes }) => html`<div class="box version">
          <div class="row">
            <strong>FHIR ${vc.version}</strong>
            <span class="muted">valid TestScript</span>${pill(validationPill(vc.valid.state))}
            <span class="muted">invalid TestScript</span>${pill(validationPill(vc.invalid.state))}
            <span class="pill ${versionReady ? 'ok' : 'bad'}">${versionReady ? 'ready' : 'not ready'}</span>
          </div>
          ${messageList(notes, 'bad')}
          ${vc.valid.reason ? html`<div class="muted">Valid one: ${vc.valid.reason}</div>` : nothing} ${vc.invalid.reason ? html`<div class="muted">Invalid one: ${vc.invalid.reason}</div>` : nothing}
        </div>`,
      )}
    </section>`;
  }

  private async save(): Promise<void> {
    const f = this.form;
    if (!f) return;
    const profile = validatorProfile(f);
    try {
      if (f.id === '') await this.api.createValidator(profile);
      else await this.api.updateValidator(f.id, profile);
      this.form = undefined;
      this.failure = undefined;
      await this.load();
    } catch (e) {
      this.failure = describeError(e);
    }
  }

  private async check(id: string): Promise<void> {
    this.checking = id;
    try {
      this.checks = { ...this.checks, [id]: await this.api.checkValidator(id) };
      this.failure = undefined;
    } catch (e) {
      this.failure = describeError(e);
    } finally {
      this.checking = undefined;
    }
  }

  private async deleteEntry(v: ValidatorView): Promise<void> {
    if (!window.confirm(`Take the validator ${v.name} out of the workspace? It keeps running.`)) return;
    try {
      await this.api.deleteValidator(v.id);
      this.checks = Object.fromEntries(Object.entries(this.checks).filter(([id]) => id !== v.id));
      this.failure = undefined;
      await this.load();
    } catch (e) {
      this.failure = describeError(e);
    }
  }
}
customElements.define('wb-validators', WbValidators);
