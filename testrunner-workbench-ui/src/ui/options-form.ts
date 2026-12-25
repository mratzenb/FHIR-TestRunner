import { LitElement, html, nothing } from 'lit';
import type { OptionView } from '../api/types';
import { defaultValues, optionProblems, type OptionValues } from '../lib/options';
import { base, checked, val } from './common';

/**
 * A form drawn from the options a generator declares, so that a generator the front end has never seen has one (ADR-0037):
 * `string` is a text input, `text` a text area with one value per line, `boolean` a check box, `integer` a number input and
 * `choice` a select of its allowed values. The values are the owner's (`values`, started from `defaultValues`); every change
 * is reported by `values-change` with all of them.
 */
export class WbOptionsForm extends LitElement {
  static styles = [base];
  static properties = { options: { attribute: false }, values: { attribute: false } };
  options: readonly OptionView[] = [];
  values: OptionValues = {};

  render() {
    if (this.options.length === 0) return html`<p class="muted">This generator has no options.</p>`;
    const problems = optionProblems(this.options, this.values);
    return html`${this.options.map((option) => this.renderOption(option, problems[option.name]))}`;
  }

  private current(option: OptionView): string {
    return this.values[option.name] ?? defaultValues([option])[option.name] ?? '';
  }

  private renderOption(option: OptionView, problem: string | undefined) {
    const value = this.current(option);
    const mark = option.required ? html`<span class="bad" title="Required"> *</span>` : nothing;
    const set = (next: string): void => {
      this.dispatchEvent(new CustomEvent<OptionValues>('values-change', { detail: { ...this.values, [option.name]: next }, bubbles: true, composed: true }));
    };
    let control;
    switch (option.type) {
      case 'boolean':
        control = html`<label class="row"><input type="checkbox" .checked=${value === 'true'} @change=${(e: Event) => set(checked(e) ? 'true' : 'false')} /> ${option.label}${mark}</label>`;
        break;
      case 'text':
        control = html`<label for=${option.name}>${option.label}${mark} <span class="muted">(one value per line)</span></label>
          <textarea id=${option.name} class="wide mono" rows="3" .value=${value} @input=${(e: Event) => set(val(e))}></textarea>`;
        break;
      case 'integer':
        control = html`<label for=${option.name}>${option.label}${mark}</label><input id=${option.name} type="number" step="1" .value=${value} @input=${(e: Event) => set(val(e))} />`;
        break;
      case 'choice':
        control = html`<label for=${option.name}>${option.label}${mark}</label>
          <select id=${option.name} .value=${value} @change=${(e: Event) => set(val(e))}>
            ${option.required ? nothing : html`<option value="" ?selected=${value === ''}>default</option>`}
            ${option.allowedValues.map((allowed) => html`<option value=${allowed} ?selected=${allowed === value}>${allowed}</option>`)}
          </select>`;
        break;
      default:
        control = html`<label for=${option.name}>${option.label}${mark}</label><input id=${option.name} class="wide" type="text" .value=${value} @input=${(e: Event) => set(val(e))} />`;
    }
    return html`<div class="option" data-option=${option.name}>
      ${control}
      ${option.description ? html`<div class="muted">${option.description}</div>` : nothing}
      ${problem ? html`<div class="warn problem">${problem}</div>` : nothing}
    </div>`;
  }
}
customElements.define('wb-options-form', WbOptionsForm);
