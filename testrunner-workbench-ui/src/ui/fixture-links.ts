import { LitElement, html, nothing } from 'lit';
import type { FixtureLink } from '../api/types';
import { base, messageList } from './common';

/**
 * The fixtures a TestScript names (ADR-0038): for each the file it resolves to – or that it resolves to nothing, with the file
 * names the runner looked for – what autocreate and autodelete do, who uses it, and what this runner does with it beyond the
 * specification. Those notes are information: they are never coloured as an error.
 */
export class WbFixtureLinks extends LitElement {
  static styles = [base];
  static properties = { fixtures: { attribute: false } };
  fixtures: readonly FixtureLink[] = [];

  render() {
    if (this.fixtures.length === 0) return html`<p class="muted">The TestScript names no fixture.</p>`;
    return html`<table>
      <thead><tr><th>Fixture</th><th>Reference</th><th>Resolves to</th><th>Lifecycle</th><th>Used by</th></tr></thead>
      <tbody>${this.fixtures.map((fixture) => this.renderFixture(fixture))}</tbody>
    </table>`;
  }

  private renderFixture(fixture: FixtureLink) {
    return html`<tr class="fixture">
      <td class="mono">${fixture.id}${fixture.resourceType ? html`<div class="muted">${fixture.resourceType}${fixture.resourceId ? `/${fixture.resourceId}` : ''}</div>` : nothing}</td>
      <td class="mono wrap">${fixture.reference ?? html`<span class="muted">none</span>`}</td>
      <td>${this.renderOrigin(fixture)}</td>
      <td>
        <div class="row">
          ${fixture.autocreate ? html`<span class="pill">autocreate</span>` : nothing}${fixture.autodelete ? html`<span class="pill">autodelete</span>` : nothing}
        </div>
      </td>
      <td>${fixture.usedBy.length === 0 ? html`<span class="muted">not used</span>` : messageList(fixture.usedBy)}</td>
    </tr>
    ${fixture.notes.length > 0 ? html`<tr class="notes"><td colspan="5"><ul class="plain neutral">${fixture.notes.map((note) => html`<li>ℹ ${note}</li>`)}</ul></td></tr>` : nothing}`;
  }

  private renderOrigin(fixture: FixtureLink) {
    switch (fixture.origin) {
      case 'example-instance':
        return html`<span class="mono">${fixture.file ?? 'an Example Instance'}</span>${fixture.location === 'draft' ? html` <span class="pill neutral">in the draft</span>` : nothing}`;
      case 'contained':
        return html`contained in the TestScript`;
      case 'missing':
        return html`<span class="pill bad">MISSING</span>
          ${fixture.tried.length > 0 ? html`<div class="muted">Looked for: <span class="mono">${fixture.tried.join(', ')}</span></div>` : nothing}`;
      default:
        return html`<span class="muted">no resource</span>`;
    }
  }
}
customElements.define('wb-fixture-links', WbFixtureLinks);
