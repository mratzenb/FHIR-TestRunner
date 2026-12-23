import { LitElement, html, nothing } from 'lit';
import type { Failure } from '../lib/problems';
import { base } from './common';

/** A failure of a request: what the workbench said, in its own words (the API's problem details). */
export class WbProblem extends LitElement {
  static styles = [base];
  static properties = { failure: { attribute: false } };
  failure: Failure | undefined;

  render() {
    const failure = this.failure;
    if (!failure) return nothing;
    return html`<div class="box bad" role="alert">
      <strong>${failure.title}</strong>
      <ul class="plain">
        ${failure.messages.map((message) => html`<li>${message}</li>`)}
      </ul>
    </div>`;
  }
}
customElements.define('wb-problem', WbProblem);
