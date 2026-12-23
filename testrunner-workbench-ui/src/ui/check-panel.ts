import { LitElement, html, nothing } from 'lit';
import type { CheckedTestScript, ProfileCoverageView } from '../api/types';
import { checkPill } from '../lib/validation';
import { base, messageList, pill } from './common';
import './fixture-links';

const COVERAGE_TONE: Record<string, string> = { defined: 'ok', undefined: 'warn', 'no-igs': 'warn' };

/**
 * What the read and the check of a TestScript say, before anything is sent (ADR-0034): the version, what was ignored while
 * reading, the problems a run would report – each naming its place – the warnings, the fixtures and whether the profiles are
 * defined by the IGs of the suite.
 */
export class WbCheckPanel extends LitElement {
  static styles = [base];
  static properties = { check: { attribute: false } };
  check: CheckedTestScript | undefined;

  render() {
    const check = this.check;
    if (!check) return nothing;
    return html`<div class="box">
      <div class="row">
        <strong>Check</strong>${pill(checkPill(check.state))}
        <span class="muted">
          ${[check.name, check.version ? `FHIR ${check.version}` : undefined, check.state === 'unreadable' ? undefined : `${check.tests} test${check.tests === 1 ? '' : 's'}`, check.format.toUpperCase()]
            .filter(Boolean)
            .join(' · ')}
        </span>
      </div>
      ${check.state === 'unreadable' ? html`<p class="bad">It is no TestScript of any version this workbench has a module for.</p>` : nothing}
      ${this.group('Ignored while reading', check.readWarnings, 'warn')} ${this.group('Problems – a run reports each as an error', check.problems, 'bad')}
      ${this.group('Warnings – a run reports them before it sends anything, and goes on', check.warnings, 'warn')}
      ${check.state === 'ok' && check.problems.length === 0 ? html`<p class="ok">No problems: a run would not stop before it sends.</p>` : nothing}
      <h3>Fixtures</h3>
      <wb-fixture-links .fixtures=${check.fixtures}></wb-fixture-links>
      <h3>Profiles</h3>
      ${check.profiles.length === 0 ? html`<p class="muted">The TestScript names no profile.</p>` : html`<ul class="plain">${check.profiles.map((profile) => this.renderProfile(profile))}</ul>`}
    </div>`;
  }

  private group(title: string, messages: readonly string[], tone: string) {
    if (messages.length === 0) return nothing;
    return html`<div class="${tone}"><strong>${title}</strong>${messageList(messages)}</div>`;
  }

  private renderProfile(profile: ProfileCoverageView) {
    return html`<li class="profile">
      <span class="pill ${COVERAGE_TONE[profile.status] ?? 'warn'}">${profile.status}</span>
      <span class="mono">${profile.canonical}</span>
      ${profile.message ? html`<span class="muted"> – ${profile.message}</span>` : nothing}
      ${profile.definedBy.length > 0 ? html`<div class="muted">Defined by ${profile.definedBy.join(', ')}</div>` : nothing}
      ${profile.alsoDefined.map(
        (similar) => html`<div class="muted hint">Defined by IG ${similar.ig} as <span class="mono">${similar.url}</span> (${similar.name})${similar.inSuite ? '' : ' – an IG of the workspace that this suite does not use'}</div>`,
      )}
    </li>`;
  }
}
customElements.define('wb-check-panel', WbCheckPanel);
