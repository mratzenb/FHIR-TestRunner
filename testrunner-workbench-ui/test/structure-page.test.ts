import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from '../src/api/client';
import type { CheckSpec, CheckedTestScript, FieldSpec, Structure, StructureAction, StructurePart, StructureSchema } from '../src/api/types';
import type { WbStructure } from '../src/ui/structure';
import type { WbTestScriptEdit } from '../src/ui/testscript-edit';
import { choose, deferred, fakeApi, find, findAll, flush, mount, textOf, typeInto } from './helpers';

vi.mock('../src/ui/editor', async () => await import('./editor-mock'));
await import('../src/ui/structure');
await import('../src/ui/testscript-edit');

const spec = (name: string, change: Partial<FieldSpec> = {}): FieldSpec => ({ name, label: `${name} label`, description: `${name} help`, type: 'string', choices: [], refers: 'none', advanced: false, ...change });
const check = (name: string, change: Partial<CheckSpec> = {}): CheckSpec => ({ name, label: `${name} label`, description: `${name} help`, type: 'string', choices: [], refers: 'none', example: `${name}-example`, operators: ['equals', 'notEquals'], comparesWithValue: false, supported: true, ...change });

const schema: StructureSchema = {
  version: 'R4',
  operation: [spec('type', { type: 'coding', choices: ['read', 'create', 'search'] }), spec('resource'), spec('accept', { type: 'code', choices: ['json', 'xml'] }), spec('sourceId', { refers: 'ids' }), spec('targetId', { refers: 'ids' }), spec('label', { advanced: true }), spec('encodeRequestUrl', { type: 'boolean', advanced: true })],
  assertion: [spec('operator', { type: 'code' }), spec('value'), spec('sourceId', { refers: 'ids' }), spec('warningOnly', { type: 'boolean' }), spec('description', { advanced: true })],
  checks: [check('resource'), check('responseCode', { operators: ['equals', 'in'] }), check('path', { comparesWithValue: true }), check('validateProfileId', { operators: [], refers: 'profiles', example: '' }), check('requestMethod', { supported: false, operators: [], unsupportedReason: 'it checks a request the system under test received' })],
  operations: [{ code: 'read', label: 'read', defaultMethod: 'GET', needsSource: false, needsResource: true, fixedUrl: false, allowsTargetId: true, allowsParams: true }],
  operators: ['equals', 'in'],
  newOperation: { type: 'read' },
  newAssertion: { responseCode: '200' },
};

const operation = (path: string, ...fields: [string, string][]): StructureAction => ({ path, kind: 'operation', summary: 'create Patient with patient', fields: fields.map(([name, value]) => ({ name, value })), others: [] });
const assertion = (path: string, ...fields: [string, string][]): StructureAction => ({ path, kind: 'assert', summary: 'status code is 201', fields: fields.map(([name, value]) => ({ name, value })), others: [] });
const part = (kind: StructurePart['kind'], path: string, actions: StructureAction[], change: Partial<StructurePart> = {}): StructurePart => ({ kind, path, allowsAssertions: kind !== 'teardown', actions, ...change });

function structure(change: Partial<Structure> = {}): Structure {
  return {
    version: 'R4',
    format: 'json',
    text: 'T0',
    editable: true,
    sections: [
      part('setup', 'setup', []),
      part('test', 'test[0]', [{ ...operation('test[0].action[0]', ['type', 'create'], ['resource', 'Patient'], ['sourceId', 'patient']), others: ['requestHeader'] }, assertion('test[0].action[1]', ['responseCode', '201'], ['warningOnly', 'false'])], { name: 'create', description: 'creates one' }),
      part('test', 'test[1]', [], { name: 'second' }),
      part('teardown', 'teardown', []),
    ],
    ids: ['patient', 'created'],
    profileIds: ['p1'],
    ...change,
  };
}

async function open(methods: Record<string, unknown> = {}, props: Partial<WbStructure> = {}) {
  const api = { structureTestScript: vi.fn().mockResolvedValue(structure()), getTestScriptSchema: vi.fn().mockResolvedValue(schema), ...methods };
  const element = mount<WbStructure>('wb-structure', { api: fakeApi(api), suite: 'AT', text: 'T0', ...props });
  await flush(element);
  return { element, api: api as Record<string, ReturnType<typeof vi.fn>> };
}

const action = (element: HTMLElement, path: string) => find(element, `.action[data-path="${path}"]`) as HTMLElement;
const click = (element: HTMLElement, selector: string): void => (find(element, selector) as HTMLElement).click();

afterEach(() => {
  document.body.innerHTML = '';
});

describe('wb-structure: what is shown', () => {
  it('describes the TestScript by its parts, asks the server for the schema of its version once, and offers the ids it can refer to', async () => {
    const { element, api } = await open();

    expect(api['structureTestScript']).toHaveBeenCalledExactlyOnceWith('AT', { text: 'T0', edits: [] });
    expect(api['getTestScriptSchema']).toHaveBeenCalledExactlyOnceWith('R4');
    expect(findAll(element, '.part').map((p) => p.getAttribute('data-path'))).toEqual(['setup', 'test[0]', 'test[1]', 'teardown']);
    expect(textOf(find(element, '.part.setup') as HTMLElement)).toContain('No action');
    expect(findAll(element, '.action').map((a) => a.getAttribute('data-path'))).toEqual(['test[0].action[0]', 'test[0].action[1]']);
    expect(textOf(action(element, 'test[0].action[0]'))).toContain('create Patient with patient');
    expect(findAll(element, '#ids option').map((o) => o.getAttribute('value'))).toEqual(['patient', 'created']);
    expect(findAll(element, '#operation-types option').map((o) => o.getAttribute('value'))).toEqual(['read', 'create', 'search']);
    expect((find(element, '.test-name') as HTMLInputElement).value).toBe('create');
  });

  it('draws an operation from the schema: the elements that are not advanced, the advanced ones it has under more, and what it leaves as it is', async () => {
    const { element } = await open();
    const card = action(element, 'test[0].action[0]');

    expect(findAll(find(card, '.fields') as HTMLElement, '.control').map((c) => c.className.split(' ')[1])).toEqual(['el-type', 'el-resource', 'el-accept', 'el-sourceId', 'el-targetId']);
    expect((find(card, '.el-type input') as HTMLInputElement).value).toBe('create');
    expect(find(card, '.el-type input')?.getAttribute('list')).toBe('operation-types');
    expect(find(card, '.el-sourceId input')?.getAttribute('list')).toBe('ids');
    expect(findAll(card, 'details.more .control').map((c) => c.className.split(' ')[1])).toEqual(['el-label', 'el-encodeRequestUrl']);
    expect(textOf(find(card, '.others') as HTMLElement)).toContain('Also has requestHeader');
    expect(find(card, '.type-hint')).toBeUndefined();
  });

  it('connects every label to the field beside it, also where parts have the same elements', async () => {
    const { element } = await open();
    const labels = findAll(element, 'label[for]') as HTMLLabelElement[];
    const ids = findAll(element, '[id]').map((e) => e.id);

    expect(labels.length).toBeGreaterThan(5);
    for (const label of labels) expect(label.control?.closest('div'), label.htmlFor).toBe(label.closest('div'));
    expect(new Set(ids).size).toBe(ids.length);
  });

  it('says in a line what a type of operation needs and takes', async () => {
    const parts = structure().sections;
    parts[1] = part('test', 'test[0]', [operation('test[0].action[0]', ['type', 'read'])]);
    const { element } = await open({ structureTestScript: vi.fn().mockResolvedValue(structure({ sections: parts })) });

    expect(textOf(find(action(element, 'test[0].action[0]'), '.type-hint') as HTMLElement)).toBe('GET by default · needs a resource type with parameters');
  });

  it('draws an assertion around its check: which check, its value, the operators that check allows, and the value only where one is compared with', async () => {
    const { element } = await open();
    const card = action(element, 'test[0].action[1]');

    expect((find(card, 'select.check') as HTMLSelectElement).value).toBe('responseCode');
    expect([...(find(card, 'select.check') as HTMLSelectElement).options].map((o) => o.value)).toEqual(['resource', 'responseCode', 'path', 'validateProfileId', 'requestMethod']);
    expect((find(card, '.check-value input') as HTMLInputElement).value).toBe('201');
    expect([...(find(card, 'select.operator') as HTMLSelectElement).options].map((o) => o.value)).toEqual(['', 'equals', 'in']);
    expect(textOf(find(card, '.check-hint') as HTMLElement)).toBe('responseCode help');
    expect(find(card, '.el-value')).toBeUndefined();
    expect(find(card, '.el-warningOnly select')).toBeDefined();
    expect(find(card, '.unsupported')).toBeUndefined();
  });

  it('says that the runner cannot evaluate a check it does, and shows no operator for a check that ignores it', async () => {
    const parts = structure().sections;
    parts[1] = part('test', 'test[0]', [assertion('test[0].action[0]', ['requestMethod', 'get']), assertion('test[0].action[1]', ['validateProfileId', 'p1']), assertion('test[0].action[2]', ['label', 'nothing checked'])]);
    const { element } = await open({ structureTestScript: vi.fn().mockResolvedValue(structure({ sections: parts })) });

    expect(textOf(find(action(element, 'test[0].action[0]'), '.unsupported') as HTMLElement)).toContain('a request the system under test received');
    expect(find(action(element, 'test[0].action[1]'), 'select.operator')).toBeUndefined();
    expect(find(action(element, 'test[0].action[1]'), '.check-value input')?.getAttribute('list')).toBe('profile-ids');
    expect(textOf(action(element, 'test[0].action[2]'))).toContain('An assertion checks exactly one thing');
  });

  it('says why a TestScript is not edited as parts and offers no control', async () => {
    const { element } = await open({ structureTestScript: vi.fn().mockResolvedValue(structure({ editable: false, reason: 'A TestScript in XML is edited as text', sections: [] })) });

    expect(textOf(find(element, '.not-editable') as HTMLElement)).toContain('A TestScript in XML is edited as text');
    expect(find(element, 'button.add-test')).toBeUndefined();
  });

  it('shows what the text holds as it changes: a text typed elsewhere is described again, one that it wrote itself is not asked for twice', async () => {
    const structureTestScript = vi.fn().mockImplementation((_suite: string, body: { text: string }) => Promise.resolve(structure({ text: body.text })));
    const { element } = await open({ structureTestScript });
    expect(structureTestScript).toHaveBeenCalledTimes(1);

    element.text = 'T1';
    await flush(element);
    expect(structureTestScript).toHaveBeenCalledTimes(2);
    expect(structureTestScript.mock.calls[1]).toEqual(['AT', { text: 'T1', edits: [] }]);

    element.text = 'T1';
    await flush(element);
    expect(structureTestScript).toHaveBeenCalledTimes(2);
  });

  it('shows the problem the server found and keeps what it showed', async () => {
    const structureTestScript = vi.fn().mockResolvedValueOnce(structure()).mockRejectedValue(new ApiError(400, { type: 'urn:testrunner:problem:validation', title: 'The request is not acceptable', status: 400, problems: ['Edit 1 (set): there is no test[9]'] }));
    const { element } = await open({ structureTestScript });

    click(element, 'button.add-test');
    await flush(element);

    expect(textOf(element)).toContain('there is no test[9]');
    expect(findAll(element, '.part')).toHaveLength(4);
  });
});

describe('wb-structure: edits', () => {
  beforeEach(() => vi.useRealTimers());

  async function edited(change: (api: Record<string, ReturnType<typeof vi.fn>>, element: WbStructure) => void | Promise<void>, answer: Structure = structure({ text: 'T1' })) {
    const structureTestScript = vi.fn().mockResolvedValueOnce(structure()).mockResolvedValue(answer);
    const { element, api } = await open({ structureTestScript });
    const changes: string[] = [];
    element.addEventListener('structure-change', (e) => changes.push((e as CustomEvent<string>).detail));
    await change(api, element);
    await flush(element);
    return { element, api, changes, edits: () => (structureTestScript.mock.calls.at(1)?.[1] as { text: string; edits: unknown[] }) };
  }

  it('sets an element by the path of its action and gives the new text to whoever shows it', async () => {
    const { edits, changes, element } = await edited((_api, element) => {
      typeInto(find<HTMLInputElement>(action(element, 'test[0].action[0]'), '.el-resource input') as HTMLInputElement, 'Organization');
      (find(action(element, 'test[0].action[0]'), '.el-resource input') as HTMLElement).dispatchEvent(new Event('change', { bubbles: true }));
    });

    expect(edits()).toEqual({ text: 'T0', edits: [{ op: 'set', path: 'test[0].action[0]', name: 'resource', value: 'Organization', fields: {} }] });
    expect(changes).toEqual(['T1']);
    expect(element.structure?.text).toBe('T1');
  });

  it('clears an element that is emptied, and sets a boolean and a code from their selects', async () => {
    const { api, element } = await edited((_api, element) => {
      const input = find<HTMLInputElement>(action(element, 'test[0].action[0]'), '.el-resource input') as HTMLInputElement;
      input.value = '';
      input.dispatchEvent(new Event('change', { bubbles: true }));
    });
    expect(api['structureTestScript']?.mock.calls[1]?.[1].edits).toEqual([{ op: 'clear', path: 'test[0].action[0]', name: 'resource', fields: {} }]);

    choose(find<HTMLSelectElement>(action(element, 'test[0].action[1]'), '.el-warningOnly select') as HTMLSelectElement, 'true');
    await flush(element);
    expect(api['structureTestScript']?.mock.calls[2]?.[1].edits).toEqual([{ op: 'set', path: 'test[0].action[1]', name: 'warningOnly', value: 'true', fields: {} }]);

    choose(find<HTMLSelectElement>(action(element, 'test[0].action[1]'), 'select.operator') as HTMLSelectElement, 'in');
    await flush(element);
    expect(api['structureTestScript']?.mock.calls[3]?.[1].edits).toEqual([{ op: 'set', path: 'test[0].action[1]', name: 'operator', value: 'in', fields: {} }]);
    choose(find<HTMLSelectElement>(action(element, 'test[0].action[1]'), 'select.operator') as HTMLSelectElement, '');
    await flush(element);
    expect(api['structureTestScript']?.mock.calls[4]?.[1].edits).toEqual([{ op: 'clear', path: 'test[0].action[1]', name: 'operator', fields: {} }]);
  });

  it('changes what an assertion checks by setting the new check to its example – the server replaces the old one', async () => {
    const { edits } = await edited((_api, element) => choose(find<HTMLSelectElement>(action(element, 'test[0].action[1]'), 'select.check') as HTMLSelectElement, 'resource'));

    expect(edits().edits).toEqual([{ op: 'set', path: 'test[0].action[1]', name: 'resource', value: 'resource-example', fields: {} }]);
  });

  it('starts a check that refers to an id with the first id the TestScript has, and one that refers to a profile with its first', async () => {
    const parts = structure().sections;
    parts[1] = part('test', 'test[0]', [assertion('test[0].action[0]', ['label', 'x'])]);
    const schemaWith = { ...schema, checks: [check('minimumId', { refers: 'ids', example: '' }), check('validateProfileId', { refers: 'profiles', example: '', operators: [] })] };
    const structureTestScript = vi.fn().mockResolvedValue(structure({ sections: parts }));
    const { element } = await open({ structureTestScript, getTestScriptSchema: vi.fn().mockResolvedValue(schemaWith) });

    choose(find<HTMLSelectElement>(element, 'select.check') as HTMLSelectElement, 'minimumId');
    await flush(element);
    expect(structureTestScript.mock.calls[1]?.[1].edits).toEqual([{ op: 'set', path: 'test[0].action[0]', name: 'minimumId', value: 'patient', fields: {} }]);
    choose(find<HTMLSelectElement>(element, 'select.check') as HTMLSelectElement, 'validateProfileId');
    await flush(element);
    expect(structureTestScript.mock.calls[2]?.[1].edits[0].value).toBe('p1');
  });

  it('adds an operation or an assertion to a part with what the schema says a new one starts with – and none to the teardown', async () => {
    const { api, element } = await edited(() => click(find(document.body, 'wb-structure') as HTMLElement, '.part.test .add-operation'));
    expect(api['structureTestScript']?.mock.calls[1]?.[1].edits).toEqual([{ op: 'add-action', path: 'test[0]', kind: 'operation', fields: { type: 'read' } }]);

    click(find(element, '.part.test') as HTMLElement, '.add-assertion');
    await flush(element);
    expect(api['structureTestScript']?.mock.calls[2]?.[1].edits).toEqual([{ op: 'add-action', path: 'test[0]', kind: 'assert', fields: { responseCode: '200' } }]);
    expect(find(find(element, '.part.teardown') as HTMLElement, '.add-assertion')).toBeUndefined();
    expect(textOf(find(element, '.part.teardown') as HTMLElement)).toContain('operations only');
  });

  it('moves and removes actions and tests, and does not offer a move out of the list', async () => {
    const { api, element } = await edited(() => undefined);
    const first = action(element, 'test[0].action[0]');
    const last = action(element, 'test[0].action[1]');
    expect((find(first, '.move-up') as HTMLButtonElement).disabled).toBe(true);
    expect((find(last, '.move-down') as HTMLButtonElement).disabled).toBe(true);

    (find(last, '.move-up') as HTMLElement).click();
    await flush(element);
    (find(first, '.remove-action') as HTMLElement).click();
    await flush(element);
    const second = find(element, '.part[data-path="test[1]"]') as HTMLElement;
    (find(second, '.move-up') as HTMLElement).click();
    await flush(element);
    (find(second, '.remove-test') as HTMLElement).click();
    await flush(element);
    click(element, 'button.add-test');
    await flush(element);

    expect(api['structureTestScript']?.mock.calls.slice(1).map((c) => (c[1] as { edits: unknown[] }).edits[0])).toEqual([
      { op: 'move-action', path: 'test[0].action[1]', index: 0, fields: {} },
      { op: 'remove-action', path: 'test[0].action[0]', fields: {} },
      { op: 'move-test', path: 'test[1]', index: 0, fields: {} },
      { op: 'remove-test', path: 'test[1]', fields: {} },
      { op: 'add-test', name: 'test 3', fields: {} },
    ]);
  });

  it('sets the name and the description of a test', async () => {
    const { api, element } = await edited(() => undefined);

    const name = find<HTMLInputElement>(element, '.part[data-path="test[0]"] .test-name') as HTMLInputElement;
    name.value = 'create-it';
    name.dispatchEvent(new Event('change', { bubbles: true }));
    await flush(element);

    expect(api['structureTestScript']?.mock.calls[1]?.[1].edits).toEqual([{ op: 'set', path: 'test[0]', name: 'name', value: 'create-it', fields: {} }]);
  });

  it('takes one edit at a time: the controls are off while one is on its way', async () => {
    const answer = deferred<Structure>();
    const structureTestScript = vi.fn().mockResolvedValueOnce(structure()).mockReturnValueOnce(answer.promise);
    const { element } = await open({ structureTestScript });

    click(element, 'button.add-test');
    await flush(element);
    expect((find(element, 'button.add-test') as HTMLButtonElement).disabled).toBe(true);
    click(element, 'button.add-test');
    expect(structureTestScript).toHaveBeenCalledTimes(2);

    answer.resolve(structure({ text: 'T1' }));
    await flush(element);
    expect((find(element, 'button.add-test') as HTMLButtonElement).disabled).toBe(false);
  });
});

describe('wb-testscript-edit: the TestScript as text or as its parts', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => {
    vi.useRealTimers();
    document.body.innerHTML = '';
  });

  const checked: CheckedTestScript = { state: 'ok', format: 'json', tests: 1, destinations: [], readWarnings: [], problems: [], warnings: [], fixtures: [], profiles: [], exists: false, name: 'Read', version: 'R4', suggestedName: 'TestScript-read.json' };

  async function opened() {
    const structureTestScript = vi.fn().mockImplementation((_s: string, body: { text: string; edits: unknown[] }) => Promise.resolve(structure({ text: body.edits.length > 0 ? 'EDITED' : body.text })));
    const checkTestScript = vi.fn().mockResolvedValue(checked);
    const element = mount<WbTestScriptEdit>('wb-testscript-edit', {
      api: fakeApi({ checkTestScript, structureTestScript, getTestScriptSchema: vi.fn().mockResolvedValue(schema), listValidators: vi.fn().mockResolvedValue([]) }),
      suite: 'AT',
      doc: { text: '{"resourceType":"TestScript"}', format: 'json', writable: true },
      existing: [],
    });
    await flush(element);
    return { element, structureTestScript, checkTestScript };
  }

  it('starts as text and changes to the parts and back; the parts show the text that is there', async () => {
    const { element, structureTestScript } = await opened();
    expect(find(element, 'wb-editor')).toBeDefined();
    expect(find(element, 'wb-structure')).toBeUndefined();

    click(element, 'button.mode-structure');
    await flush(element);
    expect(find(element, 'wb-structure')).toBeDefined();
    expect(find(element, 'wb-editor')).toBeUndefined();
    expect(structureTestScript).toHaveBeenCalledWith('AT', { text: '{"resourceType":"TestScript"}', edits: [] });

    click(element, 'button.mode-text');
    await flush(element);
    expect(find(element, 'wb-editor')).toBeDefined();
  });

  it('takes the text an edit made as the text of the TestScript, and checks it as it checks what is typed', async () => {
    const { element, checkTestScript } = await opened();
    click(element, 'button.mode-structure');
    await flush(element);
    checkTestScript.mockClear();

    click(element, 'button.add-test');
    await flush(element);
    await vi.advanceTimersByTimeAsync(600);
    await flush(element);

    expect((element as unknown as { text: string }).text).toBe('EDITED');
    expect(checkTestScript).toHaveBeenCalledWith('AT', expect.objectContaining({ text: 'EDITED' }));
  });
});
