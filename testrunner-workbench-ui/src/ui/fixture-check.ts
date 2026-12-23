import { LitElement, html, nothing } from 'lit';
import type { FixtureCheck } from '../api/types';
import { expectationPill, fixtureStatePill } from '../lib/validation';
import { base, messageList, pill } from './common';
import './validation';

/**
 * What the check of a fixture says (ADR-0038): whether it is a resource and valid against the profiles it claims, read together
 * with what the author means it to be. A fixture that is meant to be invalid is not flagged for being so; the findings decide
 * what is to be acted on. Not validated is never shown as valid.
 */
export class WbFixtureCheck extends LitElement {
  static styles = [base];
  static properties = { check: { attribute: false } };
  check: FixtureCheck | undefined;

  render() {
    const check = this.check;
    if (!check) return nothing;
    const what = [check.resourceType ? `${check.resourceType}${check.resourceId ? `/${check.resourceId}` : ''}` : undefined, `FHIR ${check.version}`].filter(Boolean).join(' · ');
    return html`<div class="box">
      <div class="row">
        <strong>Fixture</strong>${pill(fixtureStatePill(check.state, check.expectation))}
        ${pill(check.savable ? { tone: 'ok', label: 'can be saved' } : { tone: 'bad', label: 'cannot be saved' })}
        <span class="muted">${what} · meant to be</span>${pill(expectationPill(check.expectation))}
      </div>
      ${check.expectation === 'invalid' && check.reason ? html`<div class="muted">Reason: ${check.reason}</div>` : nothing}
      ${check.claims.length > 0 ? html`<div class="muted">Claims ${check.claims.join(', ')}</div>` : html`<div class="muted">Claims no profile: it is validated against the base specification.</div>`}
      ${check.problems.length > 0 ? html`<div class="bad"><strong>The file itself</strong>${messageList(check.problems)}</div>` : nothing}
      ${check.findings.length > 0 ? html`<div class="warn"><strong>To act on</strong>${messageList(check.findings)}</div>` : nothing}
      ${check.notes.length > 0 ? html`<ul class="plain neutral">${check.notes.map((note) => html`<li>ℹ ${note}</li>`)}</ul>` : nothing}
      ${check.validations.map((validation) => html`<wb-validation .view=${validation} heading=${validation.profile ? 'Against the profile' : 'Against the base specification'}></wb-validation>`)}
    </div>`;
  }
}
customElements.define('wb-fixture-check', WbFixtureCheck);
