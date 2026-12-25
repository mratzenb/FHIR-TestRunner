import { css, html, nothing, type TemplateResult } from 'lit';
import type { Pill } from '../lib/validation';

/** Why a control that writes into a suite is off when the suite is outside the workspace (ADR-0031). */
export const READ_ONLY_REASON = 'The suite is outside the workspace, so the workbench does not write there.';

/** The note on a page of a suite that cannot be written: what stays possible, and that the controls that write are off. */
export function readOnlyNote(): TemplateResult {
  return html`<div class="box warn read-only" role="note">
    <strong>Read only.</strong> ${READ_ONLY_REASON} It can be read, checked and validated; the controls that write are off. Keep text as a draft, or copy it into a suite of the workspace.
  </div>`;
}

/** The reason next to a control that is off, when `writable` is false. */
export function whyOff(writable: boolean): TemplateResult | typeof nothing {
  return writable ? nothing : html`<span class="muted why-off">${READ_ONLY_REASON}</span>`;
}

/** The value of the input, select or textarea an event came from. */
export function val(event: Event): string {
  return (event.target as HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement).value;
}

/** Whether the checkbox an event came from is checked. */
export function checked(event: Event): boolean {
  return (event.target as HTMLInputElement).checked;
}

/** A state as a pill: the colour and the words come from `lib/validation`, so no view decides them again. `extra` adds a class a test or style hooks on. */
export function pill(p: Pill, extra = ''): TemplateResult {
  return html`<span class=${['pill', p.tone, extra].filter((c) => c !== '').join(' ')}>${p.label}</span>`;
}

/** The messages as a list of text, or nothing if there are none. */
export function messageList(messages: readonly string[] | undefined, tone = ''): TemplateResult | typeof nothing {
  if (!messages || messages.length === 0) return nothing;
  return html`<ul class="plain ${tone}">${messages.map((m) => html`<li>${m}</li>`)}</ul>`;
}

/** The file read by a File input, as text. */
export function readFileText(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(typeof reader.result === 'string' ? reader.result : '');
    reader.onerror = () => reject(reader.error ?? new Error('The file could not be read'));
    reader.readAsText(file);
  });
}

/** The editor of a text that is worked on gets more room than one that is looked at. */
export const tallEditor = css`
  wb-editor {
    --editor-max-height: 34rem;
  }
`;

/** The colours, each for a light and for a dark page (the page follows the system's scheme); `colours.test.ts` checks that they can be read on it. */
export const colours = css`
  :host {
    --accent: light-dark(#2563eb, #7ab0ff);
    --ok: light-dark(#15803d, #4ade80);
    --warn: light-dark(#b45309, #fbbf24);
    --bad: light-dark(#b91c1c, #f87171);
    /* behind white text, so it is the same on both */
    --primary: #2563eb;
  }
`;

/** The styles every view shares; a view adds its own. Constructable stylesheets: no inline style, as the CSP wants. */
export const base = css`
  ${colours}
  :host {
    display: block;
    --line: color-mix(in srgb, currentColor 22%, transparent);
    --soft: color-mix(in srgb, currentColor 7%, transparent);
    /* between two cards, and between two blocks in a card */
    --gap-cards: 1.25rem;
    --gap: 0.8rem;
  }
  * {
    box-sizing: border-box;
  }
  h2 {
    font-size: 1.15rem;
    margin: 0 0 0.6rem;
  }
  h3 {
    font-size: 1rem;
    margin: 1.2rem 0 0.5rem;
  }
  section,
  form {
    border: 1px solid var(--line);
    border-radius: 6px;
    padding: 1rem 1.2rem;
    margin: 0 0 var(--gap-cards);
  }
  button,
  input,
  select,
  textarea {
    font: inherit;
  }
  button {
    cursor: pointer;
    border: 1px solid var(--line);
    border-radius: 5px;
    background: var(--soft);
    color: inherit;
    padding: 0.3rem 0.75rem;
  }
  button.primary {
    background: var(--primary);
    border-color: var(--primary);
    color: white;
  }
  button.danger {
    color: var(--bad);
  }
  button:disabled {
    opacity: 0.5;
    cursor: default;
  }
  input,
  select,
  textarea {
    border: 1px solid var(--line);
    border-radius: 5px;
    padding: 0.3rem 0.5rem;
    background: transparent;
    color: inherit;
    min-width: 0;
  }
  input.wide,
  textarea.wide {
    width: 100%;
  }
  label {
    display: block;
    font-size: 0.85rem;
    margin: 0.6rem 0 0.25rem;
  }
  .row {
    display: flex;
    gap: 0.6rem;
    align-items: center;
    flex-wrap: wrap;
  }
  .row > h2,
  .row > h3,
  .row > p,
  .row > label {
    margin: 0;
  }
  .grow {
    flex: 1 1 12rem;
  }
  .muted {
    opacity: 0.7;
    font-size: 0.85rem;
  }
  .mono {
    font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
    font-size: 0.85rem;
  }
  table {
    border-collapse: collapse;
    width: 100%;
  }
  th,
  td {
    text-align: left;
    padding: 0.4rem 0.6rem;
    border-bottom: 1px solid var(--line);
    vertical-align: top;
  }
  th {
    font-size: 0.8rem;
    opacity: 0.75;
    font-weight: 600;
  }
  td.wrap {
    word-break: break-all;
  }
  .pill {
    display: inline-block;
    border: 1px solid currentColor;
    border-radius: 999px;
    padding: 0 0.5rem;
    font-size: 0.78rem;
    white-space: nowrap;
  }
  .ok {
    color: var(--ok);
  }
  .warn {
    color: var(--warn);
  }
  .bad {
    color: var(--bad);
  }
  .neutral {
    color: color-mix(in srgb, currentColor 60%, transparent);
  }
  button.link {
    border: none;
    background: none;
    padding: 0;
    color: var(--accent);
    text-decoration: underline;
  }
  ul.plain {
    list-style: none;
    padding: 0;
    margin: 0.2rem 0;
  }
  ul.plain li {
    padding: 0.15rem 0;
  }
  details > summary {
    cursor: pointer;
    font-size: 0.9rem;
  }
  .box {
    border: 1px solid currentColor;
    border-radius: 5px;
    padding: 0.7rem 0.9rem;
  }
  a {
    color: var(--accent);
  }
  /*
   * The blocks of a card do not touch: each keeps its distance to what is above it, and so does what follows a block. Nothing has
   * a distance below, so a view that shows nothing leaves no gap. :where() has no weight: the styles of a view win.
   */
  :where(:host, section, form, .box) > :where(.row, .fields, .box, table, fieldset, details, wb-editor),
  :where(:host, section, form, .box) > :where(.row, .fields, .box, table, fieldset, details, wb-editor) + :where(p, div, ul, button) {
    margin-top: var(--gap);
  }
  /* The padding of the card is the gap at its edges. */
  :is(section, form, .box) > :first-child {
    margin-top: 0;
  }
  :is(section, form, .box) > :last-child {
    margin-bottom: 0;
  }
`;
