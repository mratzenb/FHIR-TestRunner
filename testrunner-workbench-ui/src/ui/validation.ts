import { LitElement, css, html, nothing } from 'lit';
import type { IssueView, ValidationView } from '../api/types';
import { position, severityTone, validationPill } from '../lib/validation';
import { base, messageList, pill } from './common';

/**
 * What validation said about a text (ADR-0035). `not-validated` is shown as that – a warning colour, those words and the reason –
 * and never as valid. An issue that has a line is a button: it asks the owner of the editor, by `goto-line`, to show that line.
 */
export class WbValidation extends LitElement {
  static styles = [
    base,
    css`
      td.pos {
        white-space: nowrap;
      }
    `,
  ];
  static properties = { view: { attribute: false }, heading: { type: String } };
  view: ValidationView | undefined;
  heading = 'Validation';

  render() {
    const view = this.view;
    if (!view) return nothing;
    const state = validationPill(view.state);
    return html`<div class="box">
      <div class="row">
        <strong>${this.heading}</strong>${pill(state)}
        <span class="muted">FHIR ${view.version}${view.profile ? ` · profile ${view.profile}` : ' · base specification'} · ${view.validator ? `validator ${view.validator}` : 'no validator answered'}</span>
      </div>
      ${state.tone === 'warn'
        ? html`<p class="warn">Not validated${view.reason ? `: ${view.reason}` : ''}. Nothing is known about its validity.</p>`
        : view.reason
          ? html`<p class="muted">${view.reason}</p>`
          : nothing}
      ${view.igs.length > 0 ? html`<div class="muted">IGs told to the validator: ${view.igs.join(', ')}</div>` : nothing}
      ${messageList(view.warnings, 'warn')}
      ${view.issues.length > 0
        ? html`<table>
            <thead><tr><th>Severity</th><th>Message</th><th>Where</th><th>Line</th></tr></thead>
            <tbody>${view.issues.map((issue) => this.renderIssue(issue))}</tbody>
          </table>`
        : state.tone === 'ok'
          ? html`<p class="muted">No issues.</p>`
          : nothing}
    </div>`;
  }

  private renderIssue(issue: IssueView) {
    const at = position(issue);
    return html`<tr>
      <td><span class="pill ${severityTone(issue.severity)}">${issue.severity}</span></td>
      <td>${issue.message}</td>
      <td class="mono wrap">${issue.expression ?? ''}</td>
      <td class="pos">${at === undefined ? '' : html`<button class="link mono" title="Show the line in the editor" @click=${() => this.goto(issue)}>${at}</button>`}</td>
    </tr>`;
  }

  private goto(issue: IssueView): void {
    if (issue.line === undefined) return;
    this.dispatchEvent(new CustomEvent('goto-line', { detail: { line: issue.line, col: issue.col }, bubbles: true, composed: true }));
  }
}
customElements.define('wb-validation', WbValidation);
