import { LitElement, html, nothing } from 'lit';
import { keyed } from 'lit/directives/keyed.js';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import type { SuiteView } from '../api/types';
import { describeError, type Failure } from '../lib/problems';
import { AUTHOR_SECTIONS, authorHash, parseAuthorRoute, type AuthorRoute, type AuthorSection } from '../lib/route';
import { READ_ONLY_REASON, base, val } from './common';
import './drafts';
import './fixtures';
import './generate';
import './problem';
import './testscripts';

const TITLES: Record<AuthorSection, string> = { testscripts: 'TestScripts', fixtures: 'Fixtures', drafts: 'Drafts', generate: 'Generate' };

/**
 * Authoring (ADR-0034, ADR-0038): the TestScripts, fixtures and drafts of one suite and the generators that make drafts. The
 * suite and the section are in the address (`#/author/<suite>/fixtures`), so a link says where it points; `#/author/<suite>/fixtures/<file>` opens the file.
 */
export class WbAuthor extends LitElement {
  static styles = [base];
  static properties = { api: { attribute: false }, cspNonce: { type: String }, suites: { state: true }, route: { state: true }, failure: { state: true } };
  api: ApiClient = api;
  cspNonce: string | undefined;
  suites: SuiteView[] = [];
  route: AuthorRoute = parseAuthorRoute(window.location.hash);
  failure: Failure | undefined;

  private readonly onHash = (): void => {
    this.route = parseAuthorRoute(window.location.hash);
  };

  connectedCallback(): void {
    super.connectedCallback();
    window.addEventListener('hashchange', this.onHash);
    this.onHash();
    void this.load();
  }

  disconnectedCallback(): void {
    super.disconnectedCallback();
    window.removeEventListener('hashchange', this.onHash);
  }

  private async load(): Promise<void> {
    try {
      this.suites = await this.api.listSuites();
      this.failure = undefined;
    } catch (e) {
      this.failure = describeError(e);
    }
  }

  /** The suite of the address, else the first one. */
  private get suite(): SuiteView | undefined {
    return this.suites.find((s) => s.name === this.route.suite) ?? (this.route.suite === undefined ? this.suites[0] : undefined);
  }

  render() {
    const suite = this.suite;
    const section = this.route.section;
    return html`<section>
        <h2>Author</h2>
        <wb-problem .failure=${this.failure}></wb-problem>
        ${this.suites.length === 0
          ? this.failure
            ? nothing
            : html`<p class="muted">There is no suite yet. <a href="#/suites">Add one</a>: a folder of TestScripts with the IGs it is validated against.</p>`
          : html`<div class="row">
              <label class="row">Suite
                <select class="suite" .value=${suite?.name ?? ''} @change=${(e: Event) => (window.location.hash = authorHash(val(e), section))}>
                  ${this.route.suite !== undefined && !suite ? html`<option value="" selected>${this.route.suite} (no such suite)</option>` : nothing}
                  ${this.suites.map((s) => html`<option value=${s.name} ?selected=${s.name === suite?.name}>${s.name}</option>`)}
                </select>
              </label>
              ${suite ? html`<span class="muted mono">${suite.path}${suite.exists ? '' : ' (does not exist yet)'} · FHIR ${suite.fhirVersion} · ${suite.igs.length} IG${suite.igs.length === 1 ? '' : 's'}</span>` : nothing}
              ${suite && !suite.writable ? html`<span class="pill warn read-only-pill" title=${READ_ONLY_REASON}>read only</span>` : nothing}
            </div>
            ${suite ? html`<nav class="row sections">${AUTHOR_SECTIONS.map((s) => html`<a href=${authorHash(suite.name, s)} class=${s === section ? 'pill ok' : 'pill'}>${TITLES[s]}</a>`)}</nav>` : nothing}`}
      </section>
      ${suite ? keyed(suite.name, this.renderSection(suite, section)) : nothing}`;
  }

  private renderSection(suite: SuiteView, section: AuthorSection) {
    switch (section) {
      case 'fixtures':
        return html`<wb-fixtures .api=${this.api} .suite=${suite.name} .writable=${suite.writable} .selected=${this.route.id ?? ''} .cspNonce=${this.cspNonce}></wb-fixtures>`;
      case 'drafts':
        return html`<wb-drafts .api=${this.api} .suite=${suite.name} .writable=${suite.writable} .selected=${this.route.id ?? ''} .cspNonce=${this.cspNonce}></wb-drafts>`;
      case 'generate':
        return html`<wb-generate .api=${this.api} .suite=${suite.name} .writable=${suite.writable}></wb-generate>`;
      default:
        return html`<wb-testscripts .api=${this.api} .suite=${suite.name} .writable=${suite.writable} .cspNonce=${this.cspNonce}></wb-testscripts>`;
    }
  }
}
customElements.define('wb-author', WbAuthor);
