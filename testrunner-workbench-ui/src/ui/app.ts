import { LitElement, css, html, nothing } from 'lit';
import { api } from '../api/instance';
import type { Info } from '../api/types';
import { parseRoute, ROUTES, type Route } from '../lib/route';
import { readNonce } from '../lib/nonce';
import { describeError, type Failure } from '../lib/problems';
import { base } from './common';
import './author';
import './explore';
import './igs';
import './problem';
import './runs';
import './servers';
import './suites';
import './validators';

const TITLES: Record<Route, string> = { explore: 'Explore', author: 'Author', runs: 'Runs', validators: 'Validators', servers: 'Servers', igs: 'IGs', suites: 'Suites' };

/** The workbench: a page per job, chosen by the address (`#/servers`), so the server serves one page only. */
export class WbApp extends LitElement {
  static styles = [
    base,
    css`
      :host {
        max-width: 72rem;
        margin: 0 auto;
        padding: 1rem 1rem 2rem;
      }
      header {
        margin-bottom: 1.25rem;
        gap: 1rem;
      }
      nav a {
        text-decoration: none;
      }
    `,
  ];
  static properties = { route: { state: true }, info: { state: true }, failure: { state: true } };
  route: Route = parseRoute(window.location.hash);
  info: Info | undefined;
  failure: Failure | undefined;

  private readonly cspNonce = readNonce(document);
  private readonly onHash = (): void => {
    this.route = parseRoute(window.location.hash);
  };

  connectedCallback(): void {
    super.connectedCallback();
    window.addEventListener('hashchange', this.onHash);
    api.workbench().then(
      (info) => (this.info = info),
      (e: unknown) => (this.failure = describeError(e)),
    );
  }

  disconnectedCallback(): void {
    super.disconnectedCallback();
    window.removeEventListener('hashchange', this.onHash);
  }

  render() {
    return html`<header class="row">
        <strong>FHIR TestScript Runner workbench</strong>
        <nav class="row">${ROUTES.map((r) => html`<a href="#/${r}" class=${r === this.route ? 'pill ok' : 'pill'}>${TITLES[r]}</a>`)}</nav>
        <span class="muted grow">${this.info ? `workspace ${this.info.workspace}` : nothing}</span>
      </header>
      <wb-problem .failure=${this.failure}></wb-problem>
      <main>${this.page()}</main>`;
  }

  private page() {
    switch (this.route) {
      case 'author':
        return html`<wb-author .cspNonce=${this.cspNonce}></wb-author>`;
      case 'runs':
        return html`<wb-runs></wb-runs>`;
      case 'validators':
        return html`<wb-validators></wb-validators>`;
      case 'servers':
        return html`<wb-servers .info=${this.info}></wb-servers>`;
      case 'igs':
        return html`<wb-igs></wb-igs>`;
      case 'suites':
        return html`<wb-suites></wb-suites>`;
      default:
        return html`<wb-explore .cspNonce=${this.cspNonce}></wb-explore>`;
    }
  }
}
customElements.define('wb-app', WbApp);
