import { LitElement, html } from 'lit';
import { type HeaderRow } from '../lib/headers';
import { base, val } from './common';

/** Headers as rows of name and value; a blank row is kept at the end to type into. Fires `rows-change`. */
export class WbHeaderRows extends LitElement {
  static styles = [base];
  static properties = { rows: { attribute: false }, valuePlaceholder: { type: String } };
  rows: HeaderRow[] = [{ name: '', value: '' }];
  valuePlaceholder = 'value';

  render() {
    return html`${this.rows.map(
      (row, index) => html`<div class="row">
        <input aria-label="Name of the header" class="grow mono" placeholder="Header" .value=${row.name} @input=${(e: Event) => this.edit(index, { name: val(e) })} />
        <input aria-label="Value of the header" class="grow mono" placeholder=${this.valuePlaceholder} .value=${row.value} @input=${(e: Event) => this.edit(index, { value: val(e) })} />
      </div>`,
    )}`;
  }

  private edit(index: number, change: Partial<HeaderRow>): void {
    const rows = this.rows.map((row, i) => (i === index ? { ...row, ...change } : row));
    const last = rows[rows.length - 1];
    if (last && (last.name !== '' || last.value !== '')) rows.push({ name: '', value: '' });
    this.rows = rows;
    this.dispatchEvent(new CustomEvent('rows-change', { detail: rows, bubbles: true, composed: true }));
  }
}
customElements.define('wb-header-rows', WbHeaderRows);
