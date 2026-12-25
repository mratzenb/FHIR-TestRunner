import { LitElement, css, html, nothing, type PropertyValues, type TemplateResult } from 'lit';
import { api } from '../api/instance';
import type { ApiClient } from '../api/client';
import type { CheckSpec, FieldSpec, Structure, StructureAction, StructureEdit, StructurePart, StructureSchema } from '../api/types';
import { LatestOnly } from '../lib/latest';
import { describeError, type Failure } from '../lib/problems';
import {
  addAction,
  addTest,
  asksForValue,
  checkOf,
  choicesWith,
  clear,
  has,
  indexOfPath,
  initialValue,
  moreFields,
  moveAction,
  movedTo,
  moveTest,
  newTestName,
  operatorsOf,
  removeAction,
  removeTest,
  set,
  shownFields,
  valueOf,
} from '../lib/structure';
import { base, val } from './common';
import './problem';

/** What a control needs of an element: the fields of a field spec and of a check spec are the same. */
type Spec = Pick<FieldSpec, 'name' | 'label' | 'description' | 'type' | 'choices' | 'refers'>;

/**
 * The structured editor of a TestScript (ADR-0034, ADR-0028 P4): the operations and assertions as forms, drawn from the schema the server
 * gives, each change an edit by the path of an element that the server makes in the text. The text stays the one truth – this view
 * writes nothing but text, through <code>structure-change</code> – so every edit goes through the same gates as typing does, and what the
 * editor does not know stays in the file and is named in the card of its action.
 */
export class WbStructure extends LitElement {
  static styles = [
    base,
    css`
      .part {
        border: 1px solid var(--line);
        border-radius: 6px;
        padding: 0.7rem 1rem;
        margin: var(--gap) 0;
      }
      .action {
        border: 1px solid var(--line);
        border-left-width: 4px;
        border-radius: 5px;
        padding: 0.6rem 0.9rem;
        margin: 0.7rem 0;
      }
      .action.operation {
        border-left-color: var(--accent);
      }
      .action.assert {
        border-left-color: var(--ok);
      }
      .fields {
        display: grid;
        grid-template-columns: repeat(auto-fill, minmax(14rem, 1fr));
        gap: 0.4rem 1rem;
      }
      .fields input,
      .fields select {
        width: 100%;
      }
      button.step {
        padding: 0.1rem 0.5rem;
      }
    `,
  ];
  static properties = {
    api: { attribute: false },
    suite: { type: String },
    text: { type: String },
    structure: { state: true },
    schema: { state: true },
    busy: { state: true },
    failure: { state: true },
  };
  api: ApiClient = api;
  suite = '';
  /** The TestScript text; this view shows it and offers edits of it. */
  text = '';
  structure: Structure | undefined;
  schema: StructureSchema | undefined;
  busy = false;
  failure: Failure | undefined;

  private readonly latest = new LatestOnly();
  private readonly schemas = new Map<string, StructureSchema>();

  disconnectedCallback(): void {
    super.disconnectedCallback();
    this.latest.cancel();
  }

  protected willUpdate(changed: PropertyValues): void {
    if ((changed.has('text') || changed.has('suite')) && this.structure?.text !== this.text) void this.refresh();
  }

  private async refresh(): Promise<void> {
    const text = this.text;
    if (text.trim() === '') {
      this.latest.cancel();
      this.structure = undefined;
      return;
    }
    try {
      const structure = await this.latest.run(() => this.api.structureTestScript(this.suite, { text, edits: [] }));
      if (!structure) return;
      await this.show(structure);
      this.failure = undefined;
    } catch (e) {
      this.failure = describeError(e);
    }
  }

  private async show(structure: Structure): Promise<void> {
    let schema = this.schemas.get(structure.version);
    if (!schema && structure.editable) {
      schema = await this.api.getTestScriptSchema(structure.version);
      this.schemas.set(structure.version, schema);
    }
    this.schema = schema;
    this.structure = structure;
  }

  /** Makes the edits in the text, on the server; the text that comes back is what the editor then shows. */
  private async edit(...edits: StructureEdit[]): Promise<void> {
    if (this.busy) return;
    this.busy = true;
    try {
      const structure = await this.api.structureTestScript(this.suite, { text: this.text, edits });
      this.failure = undefined;
      await this.show(structure);
      this.dispatchEvent(new CustomEvent<string>('structure-change', { detail: structure.text, bubbles: true, composed: true }));
    } catch (e) {
      this.failure = describeError(e);
    } finally {
      this.busy = false;
    }
  }

  render() {
    const structure = this.structure;
    if (!structure) return html`<p class="muted">${this.text.trim() === '' ? 'There is no TestScript to show yet.' : 'Reading the TestScript…'}</p><wb-problem .failure=${this.failure}></wb-problem>`;
    if (!structure.editable || !this.schema) {
      return html`<div class="box warn not-editable" role="note"><strong>Not edited as parts.</strong> ${structure.reason ?? 'This text has no parts to show.'}</div>
        <wb-problem .failure=${this.failure}></wb-problem>`;
    }
    const schema = this.schema;
    return html`<div class="structure">
      <wb-problem .failure=${this.failure}></wb-problem>
      <p class="muted">
        Each change is made in the text, by the path of an element: what the runner ignores stays in the file, and the problems panel checks the result as it does for typing.
        The layout of the file is written with two spaces of indent.
      </p>
      ${structure.sections.map((part) => this.renderPart(part, schema, structure))}
      <p><button class="add-test" ?disabled=${this.busy} @click=${() => void this.edit(addTest(newTestName(structure.sections.filter((s) => s.kind === 'test').length)))}>Add test</button></p>
      <datalist id="operation-types">${(schema.operation.find((s) => s.type === 'coding')?.choices ?? []).map((c) => html`<option value=${c}></option>`)}</datalist>
      <datalist id="ids">${structure.ids.map((id) => html`<option value=${id}></option>`)}</datalist>
      <datalist id="profile-ids">${structure.profileIds.map((id) => html`<option value=${id}></option>`)}</datalist>
    </div>`;
  }

  // ---- parts

  private renderPart(part: StructurePart, schema: StructureSchema, structure: Structure) {
    const tests = structure.sections.filter((s) => s.kind === 'test');
    const index = indexOfPath(part.path);
    const title = part.kind === 'test' ? html`Test ${index + 1}` : part.kind === 'setup' ? html`Setup` : html`Teardown`;
    return html`<div class="part ${part.kind}" data-path=${part.path}>
      <div class="row">
        <h3 class="grow">${title}</h3>
        ${part.kind === 'test'
          ? html`<button class="step move-up" title="Earlier" ?disabled=${this.busy || movedTo(index, -1, tests.length) === undefined} @click=${() => void this.edit(moveTest(part.path, index - 1))}>↑</button>
              <button class="step move-down" title="Later" ?disabled=${this.busy || movedTo(index, 1, tests.length) === undefined} @click=${() => void this.edit(moveTest(part.path, index + 1))}>↓</button>
              <button class="danger remove-test" title="Remove the test" ?disabled=${this.busy} @click=${() => void this.edit(removeTest(part.path))}>✕</button>`
          : nothing}
      </div>
      ${part.kind === 'test'
        ? html`<div class="fields">
            <div><label for=${`${part.path}.name`}>Name</label><input id=${`${part.path}.name`} class="test-name" .value=${part.name ?? ''} ?disabled=${this.busy} @change=${(e: Event) => void this.edit(set(part.path, 'name', val(e)))} /></div>
            <div><label for=${`${part.path}.description`}>Description</label><input id=${`${part.path}.description`} class="test-description" .value=${part.description ?? ''} ?disabled=${this.busy} @change=${(e: Event) => void this.edit(set(part.path, 'description', val(e)))} /></div>
          </div>`
        : nothing}
      ${part.actions.length === 0 ? html`<p class="muted">No action.</p>` : nothing}
      ${part.actions.map((action, i) => this.renderAction(action, i, part.actions.length, schema, structure))}
      <div class="row">
        <button class="add-operation" ?disabled=${this.busy} @click=${() => void this.edit(addAction(part.path, 'operation', schema.newOperation))}>Add operation</button>
        ${part.allowsAssertions
          ? html`<button class="add-assertion" ?disabled=${this.busy} @click=${() => void this.edit(addAction(part.path, 'assert', schema.newAssertion))}>Add assertion</button>`
          : html`<span class="muted">The teardown holds operations only.</span>`}
      </div>
    </div>`;
  }

  // ---- actions

  private renderAction(action: StructureAction, index: number, count: number, schema: StructureSchema, structure: Structure) {
    return html`<div class="action ${action.kind}" data-path=${action.path}>
      <div class="row">
        <span class="pill">${action.kind === 'assert' ? 'assertion' : action.kind}</span>
        <strong class="summary grow">${action.summary}</strong>
        <button class="step move-up" title="Earlier" ?disabled=${this.busy || movedTo(index, -1, count) === undefined} @click=${() => void this.edit(moveAction(action.path, index - 1))}>↑</button>
        <button class="step move-down" title="Later" ?disabled=${this.busy || movedTo(index, 1, count) === undefined} @click=${() => void this.edit(moveAction(action.path, index + 1))}>↓</button>
        <button class="danger remove-action" title="Remove" ?disabled=${this.busy} @click=${() => void this.edit(removeAction(action.path))}>✕</button>
      </div>
      ${action.kind === 'operation' ? this.renderOperation(action, schema) : action.kind === 'assert' ? this.renderAssertion(action, schema, structure) : html`<p class="muted">${action.summary}</p>`}
      ${action.others.length > 0 ? html`<p class="muted others">Also has ${action.others.join(', ')}: change ${action.others.length === 1 ? 'it' : 'them'} in the text; the editor leaves ${action.others.length === 1 ? 'it' : 'them'} as ${action.others.length === 1 ? 'it is' : 'they are'}.</p>` : nothing}
    </div>`;
  }

  private renderOperation(action: StructureAction, schema: StructureSchema) {
    const type = schema.operations.find((o) => o.code === valueOf(action, 'type'));
    const more = moreFields(schema.operation, action);
    return html`<div class="fields">${shownFields(schema.operation, action).map((spec) => this.control(action.path, spec, valueOf(action, spec.name)))}</div>
      ${type ? html`<p class="muted type-hint">${typeHint(type)}</p>` : nothing}
      ${more.length > 0 ? html`<details class="more"><summary>More elements</summary><div class="fields">${more.map((spec) => this.control(action.path, spec, ''))}</div></details>` : nothing}`;
  }

  private renderAssertion(action: StructureAction, schema: StructureSchema, structure: Structure) {
    const check = checkOf(action, schema);
    const operator = valueOf(action, 'operator');
    const operators = operatorsOf(check);
    const rest = shownFields(schema.assertion, action).filter((spec) => spec.name !== 'operator' && (spec.name !== 'value' || asksForValue(check, operator) || has(action, spec.name)));
    const more = moreFields(schema.assertion, action);
    return html`<div class="fields">
        <div>
          <label for=${`${action.path}#check`}>Checks</label>
          <select id=${`${action.path}#check`} class="check" ?disabled=${this.busy} @change=${(e: Event) => this.chooseCheck(action, schema, structure, val(e))}>
            ${check ? nothing : html`<option value="" selected>(nothing is checked)</option>`}
            ${schema.checks.map((c) => html`<option value=${c.name} ?selected=${c.name === check?.name}>${c.label}${c.supported ? '' : ' – the runner cannot evaluate it'}</option>`)}
          </select>
        </div>
        ${check ? this.control(action.path, check, valueOf(action, check.name), 'check-value') : nothing}
        ${operators.length > 0
          ? html`<div>
              <label for=${`${action.path}#operator`}>Operator</label>
              <select id=${`${action.path}#operator`} class="operator" ?disabled=${this.busy} @change=${(e: Event) => void this.edit(val(e) === '' ? clear(action.path, 'operator') : set(action.path, 'operator', val(e)))}>
                <option value="" ?selected=${operator === ''}>(the default: ${check?.operators[0] ?? ''})</option>
                ${choicesWith({ choices: operators }, operator).map((o) => html`<option value=${o} ?selected=${o === operator}>${o}</option>`)}
              </select>
            </div>`
          : nothing}
        ${rest.map((spec) => this.control(action.path, spec, valueOf(action, spec.name)))}
      </div>
      ${check && !check.supported ? html`<p class="warn unsupported">${check.unsupportedReason ?? 'The runner cannot evaluate this check.'}</p>` : nothing}
      ${check ? html`<p class="muted check-hint">${check.description}</p>` : html`<p class="warn">An assertion checks exactly one thing: choose what.</p>`}
      ${more.length > 0 ? html`<details class="more"><summary>More elements</summary><div class="fields">${more.map((spec) => this.control(action.path, spec, ''))}</div></details>` : nothing}`;
  }

  private chooseCheck(action: StructureAction, schema: StructureSchema, structure: Structure, name: string): void {
    const chosen: CheckSpec | undefined = schema.checks.find((c) => c.name === name);
    if (!chosen) return;
    // the new check replaces the old one in the text (an assertion has exactly one); what it starts with is its example
    void this.edit(set(action.path, chosen.name, initialValue(chosen, structure)));
  }

  // ---- one element

  private control(path: string, spec: Spec, current: string, extraClass = ''): TemplateResult {
    const change = (value: string): void => void this.edit(value === '' ? clear(path, spec.name) : set(path, spec.name, value));
    const cls = ['control', `el-${spec.name}`, extraClass].filter((c) => c !== '').join(' ');
    const id = `${path}.${spec.name}`;
    return html`<div class=${cls} title=${spec.description}>
      <label for=${id}>${spec.label}</label>
      ${this.input(id, spec, current, change)}
    </div>`;
  }

  private input(id: string, spec: Spec, current: string, change: (value: string) => void): TemplateResult {
    if (spec.type === 'boolean') {
      return html`<select id=${id} ?disabled=${this.busy} @change=${(e: Event) => change(val(e))}>
        <option value="" ?selected=${current === ''}>(not set)</option>
        <option value="true" ?selected=${current === 'true'}>true</option>
        <option value="false" ?selected=${current === 'false'}>false</option>
      </select>`;
    }
    if (spec.type === 'code' && spec.choices.length > 0) {
      return html`<select id=${id} ?disabled=${this.busy} @change=${(e: Event) => change(val(e))}>
        <option value="" ?selected=${current === ''}>(not set)</option>
        ${choicesWith(spec, current).map((c) => html`<option value=${c} ?selected=${c === current}>${c}</option>`)}
      </select>`;
    }
    const list = spec.type === 'coding' ? 'operation-types' : spec.refers === 'ids' ? 'ids' : spec.refers === 'profiles' ? 'profile-ids' : undefined;
    return html`<input id=${id} class="mono" type=${spec.type === 'integer' ? 'number' : 'text'} list=${list ?? nothing} .value=${current} ?disabled=${this.busy} @change=${(e: Event) => change(val(e))} />`;
  }
}

/** What a type of operation needs, in a line: the method, and the elements it asks for. */
function typeHint(type: StructureSchema['operations'][number]): string {
  const needs = [type.needsSource ? 'a body to send (sourceId)' : undefined, type.needsResource ? 'a resource type with parameters' : undefined, type.fixedUrl ? 'no address of its own' : undefined].filter(Boolean);
  const forbids = [type.allowsTargetId ? undefined : 'targetId', type.allowsParams ? undefined : 'parameters'].filter(Boolean);
  return [type.defaultMethod ? `${type.defaultMethod} by default` : undefined, needs.length > 0 ? `needs ${needs.join(', ')}` : undefined, forbids.length > 0 ? `takes no ${forbids.join(' or ')}` : undefined].filter(Boolean).join(' · ');
}
customElements.define('wb-structure', WbStructure);
