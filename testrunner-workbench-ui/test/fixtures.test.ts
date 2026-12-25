import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from '../src/api/client';
import type { FixtureCheck, FixtureEntry } from '../src/api/types';
import type { WbFixtureEdit } from '../src/ui/fixture-edit';
import type { WbFixtures } from '../src/ui/fixtures';
import { revealed } from './editor-mock';
import { choose, fakeApi, find, findAll, flush, mount, textOf, tick, typeInto } from './helpers';

vi.mock('../src/ui/editor', async () => await import('./editor-mock'));
await import('../src/ui/fixture-edit');
await import('../src/ui/fixtures');

const TEXT = '{"resourceType":"Patient","id":"p1"}';

const entry = (change: Partial<FixtureEntry> = {}): FixtureEntry => ({
  file: 'Patient-p1.json', format: 'json', resourceType: 'Patient', resourceId: 'p1', claims: ['http://x/StructureDefinition/P'], expectation: 'valid', usedBy: [{ testScript: 'TestScript-read.json', fixtureId: 'p', places: ["test 'read': operation 1"] }],
  unused: false, versions: ['R4'], problems: [], size: 30, modified: '2026-12-23T10:00:00Z', ...change,
});

function fixtureCheck(change: Partial<FixtureCheck> = {}): FixtureCheck {
  return {
    resourceType: 'Patient', resourceId: 'p1', claims: [], version: 'R4', expectation: 'valid', state: 'valid',
    validations: [{ state: 'valid', version: 'R4', igs: [], issues: [], warnings: [] }], findings: [], problems: [], notes: [], savable: true, exists: false, ...change,
  };
}

describe('wb-fixtures', () => {
  afterEach(() => (document.body.innerHTML = ''));

  const entries = [
    entry(),
    entry({ file: 'Patient-unused.json', resourceId: 'unused', usedBy: [], unused: true, versions: [] }),
    entry({ file: 'Patient-bad.json', resourceId: 'bad', expectation: 'invalid', reason: 'a negative example', claims: [], problems: ['Not JSON'] }),
  ];

  async function open(extra: Record<string, unknown> = {}, props: Partial<WbFixtures> = {}) {
    const methods = { listFixtures: vi.fn().mockResolvedValue(entries), checkFixture: vi.fn().mockResolvedValue(fixtureCheck()), ...extra };
    const element = mount<WbFixtures>('wb-fixtures', { api: fakeApi(methods), suite: 'AT', ...props });
    await flush(element);
    return { element, methods };
  }

  it('lists the fixtures with what they claim, what they are meant to be and who uses them', async () => {
    const { element } = await open();

    const rows = findAll(element, 'tbody tr');
    expect(textOf(rows[0] as HTMLElement)).toContain('Patient/p1');
    expect(textOf(rows[0] as HTMLElement)).toContain('http://x/StructureDefinition/P');
    expect(textOf(rows[0] as HTMLElement)).toContain('TestScript-read.json');
    expect(textOf(rows[0] as HTMLElement)).toContain("test 'read': operation 1");
    expect(textOf(rows[0] as HTMLElement)).toContain('R4');
    expect(rows[0]?.querySelector('.pill')?.textContent).toBe('valid');
    expect(rows[2]?.querySelector('.pill')?.textContent).toBe('invalid – meant');
    expect(rows[2]?.querySelector('.pill')?.classList.contains('bad')).toBe(false);
    expect(textOf(rows[2] as HTMLElement)).toContain('a negative example');
    expect(textOf(rows[2] as HTMLElement)).toContain('Not JSON');
  });

  it('opens the file the address names, and says so if there is none', async () => {
    const getFixture = vi.fn().mockResolvedValue({ entry: entry(), text: '{"resourceType":"Patient"}', writable: true });
    const { element } = await open({ getFixture }, { selected: 'Patient-p1.json' });

    expect(getFixture).toHaveBeenCalledExactlyOnceWith('AT', 'Patient-p1.json');
    expect(find(element, 'wb-fixture-edit')).toBeDefined();

    getFixture.mockRejectedValue(new Error('There is no fixture Patient-gone.json'));
    element.selected = 'Patient-gone.json';
    await flush(element);
    expect((find(element, 'wb-problem') as HTMLElement & { failure?: { messages: string[] } }).failure?.messages).toEqual(['There is no fixture Patient-gone.json']);
  });

  it('shows a fixture nobody uses as unused – information, not an error', async () => {
    const { element } = await open();

    const unused = find(findAll(element, 'tbody tr')[1] as HTMLElement, '.pill.unused') as HTMLElement;
    expect(unused.textContent).toBe('unused');
    expect(unused.classList.contains('bad')).toBe(false);
    expect(unused.classList.contains('warn')).toBe(false);
  });

  it('opens a fixture with its text and what it is meant to be', async () => {
    const getFixture = vi.fn().mockResolvedValue({ entry: entry({ expectation: 'invalid', reason: 'negative' }), text: TEXT, writable: true });
    const { element } = await open({ getFixture });

    (findAll(element, 'button.open')[0] as HTMLButtonElement).click();
    await flush(element);

    expect(getFixture).toHaveBeenCalledExactlyOnceWith('AT', 'Patient-p1.json');
    const edit = find<WbFixtureEdit>(element, 'wb-fixture-edit') as WbFixtureEdit;
    expect(edit.doc).toEqual({ file: 'Patient-p1.json', text: TEXT, format: 'json', writable: true, expectation: 'invalid', reason: 'negative' });
    expect((find(edit, 'select.expectation-select') as HTMLSelectElement).value).toBe('invalid');
    expect((find(edit, 'input.reason') as HTMLInputElement).value).toBe('negative');
  });

  it('deletes a fixture nobody uses after a confirm', async () => {
    const deleteFixture = vi.fn().mockResolvedValue(undefined);
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(true);
    const { element, methods } = await open({ deleteFixture });

    (findAll(element, 'button.danger')[1] as HTMLButtonElement).click();
    await flush(element);

    expect(deleteFixture).toHaveBeenCalledExactlyOnceWith('AT', 'Patient-unused.json', false);
    expect(methods.listFixtures).toHaveBeenCalledTimes(2);
    confirm.mockRestore();
  });

  it('names the users of a fixture that is in use (409) and deletes it anyway only when asked', async () => {
    const conflict = new ApiError(409, { type: 'urn:testrunner:problem:conflict', title: 'x', status: 409, detail: 'used', problems: ["TestScript-read.json uses it in test 'read'"] });
    const deleteFixture = vi.fn().mockRejectedValueOnce(conflict).mockResolvedValueOnce(undefined);
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(true);
    const { element } = await open({ deleteFixture });

    (findAll(element, 'button.danger')[0] as HTMLButtonElement).click();
    await flush(element);

    const box = find(element, '.conflict') as HTMLElement;
    expect(textOf(box)).toContain("TestScript-read.json uses it in test 'read'");
    expect(textOf(box)).toContain('No Example Instance found');
    expect(deleteFixture).toHaveBeenCalledTimes(1);

    (find(element, 'button.force') as HTMLButtonElement).click();
    await flush(element);

    expect(deleteFixture).toHaveBeenLastCalledWith('AT', 'Patient-p1.json', true);
    expect(find(element, '.conflict')).toBeUndefined();
    confirm.mockRestore();
  });

  it('in a suite below the workspace, every control that writes is on', async () => {
    const { element } = await open({}, { writable: true });

    expect(find(element, '.read-only')).toBeUndefined();
    expect((find(element, 'button.new') as HTMLButtonElement).disabled).toBe(false);
    expect(findAll<HTMLButtonElement>(element, 'button.danger').map((b) => b.disabled)).toEqual([false, false, false]);
    expect(find<HTMLInputElement>(element, 'input[type=file]')?.disabled).toBe(false);
  });

  it('in a suite outside the workspace, switches off adding, importing and deleting – and says why – but still reads', async () => {
    const getFixture = vi.fn().mockResolvedValue({ entry: entry(), text: TEXT, writable: false });
    const deleteFixture = vi.fn();
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(true);
    const { element } = await open({ getFixture, deleteFixture }, { writable: false });

    expect(textOf(find(element, '.read-only') as HTMLElement)).toContain('outside the workspace');
    const add = find<HTMLButtonElement>(element, 'button.new') as HTMLButtonElement;
    expect(add.disabled).toBe(true);
    expect(add.title).toContain('outside the workspace');
    expect(textOf(find(element, '.why-off') as HTMLElement)).toContain('outside the workspace');
    expect(findAll<HTMLButtonElement>(element, 'button.danger').map((b) => b.disabled)).toEqual([true, true, true]);
    expect(find<HTMLInputElement>(element, 'input[type=file]')?.disabled).toBe(true);
    expect(find<HTMLButtonElement>(element, 'button.from-workspace')?.disabled).toBe(true);

    add.click();
    findAll<HTMLButtonElement>(element, 'button.danger')[0]?.click();
    await flush(element);
    expect(find(element, 'wb-fixture-edit')).toBeUndefined();
    expect(deleteFixture).not.toHaveBeenCalled();

    (findAll(element, 'button.open')[0] as HTMLButtonElement).click();
    await flush(element);
    const edit = find<WbFixtureEdit>(element, 'wb-fixture-edit') as WbFixtureEdit;
    expect(edit.writable).toBe(false);
    expect((find(edit, 'button.save') as HTMLButtonElement).disabled).toBe(true);
    confirm.mockRestore();
  });
});

describe('wb-fixture-edit', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    revealed.length = 0;
  });
  afterEach(() => {
    vi.useRealTimers();
    document.body.innerHTML = '';
  });

  async function open(methods: Record<string, unknown> = {}, props: Partial<WbFixtureEdit> = {}) {
    const api = { checkFixture: vi.fn().mockResolvedValue(fixtureCheck()), ...methods };
    const element = mount<WbFixtureEdit>('wb-fixture-edit', { api: fakeApi(api), suite: 'AT', doc: { text: TEXT, format: 'json', writable: true }, existing: [], ...props });
    await flush(element);
    return { element, api };
  }

  const button = (element: HTMLElement, selector: string) => find<HTMLButtonElement>(element, selector) as HTMLButtonElement;
  const typeText = (element: HTMLElement, text: string) => (find(element, 'wb-editor') as HTMLElement).dispatchEvent(new CustomEvent('editor-change', { detail: text, bubbles: true }));

  it('checks the text when opened and as it is typed, with the version and what it is meant to be', async () => {
    const { element, api } = await open({}, { doc: { file: 'Patient-p1.json', text: TEXT, format: 'json', writable: true } });
    expect(api.checkFixture).toHaveBeenCalledExactlyOnceWith('AT', { file: 'Patient-p1.json', text: TEXT, version: undefined, expectation: 'valid' });
    api.checkFixture.mockClear();

    choose(find<HTMLSelectElement>(element, 'select.version') as HTMLSelectElement, 'R5');
    typeText(element, '{"resourceType":"Patient"}');
    await vi.advanceTimersByTimeAsync(500);
    await flush(element);

    expect(api.checkFixture).toHaveBeenCalledExactlyOnceWith('AT', { file: 'Patient-p1.json', text: '{"resourceType":"Patient"}', version: 'R5', expectation: 'valid' });
  });

  it('shows the state, never not-validated as valid, and the findings to act on', async () => {
    const check = fixtureCheck({ state: 'not-validated', validations: [{ state: 'not-validated', version: 'R4', igs: [], issues: [], warnings: [], reason: 'no validator' }], findings: ['Claims a profile that no IG defines'], savable: true });
    const { element } = await open({ checkFixture: vi.fn().mockResolvedValue(check) });

    const panel = find(element, 'wb-fixture-check') as HTMLElement;
    expect(findAll(panel, '.pill').find((p) => p.textContent === 'not validated')?.classList.contains('warn')).toBe(true);
    expect(textOf(panel)).toContain('Claims a profile that no IG defines');
  });

  it('suggests the name <Type>-<id>.json from the check and adds the fixture with what it is meant to be', async () => {
    const addFixture = vi.fn().mockResolvedValue({ file: 'Patient-p1.json', check: fixtureCheck() });
    const { element } = await open({ addFixture });

    expect((find(element, 'input.name') as HTMLInputElement).value).toBe('Patient-p1.json');
    button(element, 'button.save').click();
    await flush(element);

    expect(addFixture).toHaveBeenCalledExactlyOnceWith('AT', { name: 'Patient-p1.json', text: TEXT, replace: false, version: undefined, expectation: 'valid', reason: undefined });
    expect(textOf(find(element, '.box.saved') as HTMLElement)).toContain('Saved Patient-p1.json');
    expect(find(find(element, '.box.saved') as HTMLElement, '.pill')?.textContent).toBe('saved, valid');
  });

  it('needs a reason for a fixture that is meant to be invalid, and saves it as that', async () => {
    const addFixture = vi.fn().mockResolvedValue({ file: 'Patient-p1.json', check: fixtureCheck({ expectation: 'invalid', state: 'invalid' }) });
    const { element } = await open({ addFixture });

    choose(find<HTMLSelectElement>(element, 'select.expectation-select') as HTMLSelectElement, 'invalid');
    await flush(element);
    expect(button(element, 'button.save').disabled).toBe(true);
    expect(textOf(element)).toContain('needs the reason');

    typeInto(find<HTMLInputElement>(element, 'input.reason') as HTMLInputElement, ' negative example ');
    await flush(element);
    button(element, 'button.save').click();
    await flush(element);

    expect(addFixture).toHaveBeenCalledExactlyOnceWith('AT', { name: 'Patient-p1.json', text: TEXT, replace: false, version: undefined, expectation: 'invalid', reason: 'negative example' });
    expect(find(find(element, '.box.saved') as HTMLElement, '.pill')?.textContent).toBe('saved, invalid – as meant');
  });

  it('sets only the expectation of a fixture of the suite, with the reason', async () => {
    const setFixtureExpectation = vi.fn().mockResolvedValue(entry());
    const { element } = await open({ setFixtureExpectation }, { doc: { file: 'Patient-p1.json', text: TEXT, format: 'json', writable: true } });

    choose(find<HTMLSelectElement>(element, 'select.expectation-select') as HTMLSelectElement, 'invalid');
    await flush(element);
    expect(button(element, 'button.set-expectation').disabled).toBe(true);
    typeInto(find<HTMLInputElement>(element, 'input.reason') as HTMLInputElement, 'negative');
    await flush(element);
    button(element, 'button.set-expectation').click();
    await flush(element);

    expect(setFixtureExpectation).toHaveBeenCalledExactlyOnceWith('AT', 'Patient-p1.json', { expectation: 'invalid', reason: 'negative' });
    expect(textOf(find(element, '.marked') as HTMLElement)).toContain('meant to be invalid');
  });

  it('offers "replace" only when the name exists in the suite', async () => {
    const { element } = await open({}, { existing: ['Patient-p1.json'] });

    expect(find(element, 'input.replace')).toBeDefined();
    expect(button(element, 'button.save').disabled).toBe(true);
    tick(find<HTMLInputElement>(element, 'input.replace') as HTMLInputElement);
    await flush(element);
    expect(button(element, 'button.save').disabled).toBe(false);
  });

  it('shows every problem of a refused save and offers to keep the fixture as a draft', async () => {
    const problem = { type: 'urn:testrunner:problem:check-failed', title: 'x', status: 422, detail: 'x', problems: ['Patient/p1: birthDate is not a date', 'Claims no profile'] };
    const keepDraft = vi.fn().mockResolvedValue({ id: 'DRAFT-0004' });
    const { element } = await open({ addFixture: vi.fn().mockRejectedValue(new ApiError(422, problem)), keepDraft });

    button(element, 'button.save').click();
    await flush(element);
    expect(textOf(find(element, 'wb-problem') as HTMLElement)).toContain('Patient/p1: birthDate is not a date');
    expect(textOf(find(element, 'wb-problem') as HTMLElement)).toContain('Claims no profile');
    button(element, 'button.keep').click();
    await flush(element);

    expect(keepDraft).toHaveBeenCalledExactlyOnceWith({ suite: 'AT', label: 'Patient-p1.json', artifacts: [{ kind: 'fixture', name: 'Patient-p1.json', content: TEXT, expectation: 'valid', reason: undefined }] });
    expect(find<HTMLAnchorElement>(element, '.kept a')?.getAttribute('href')).toBe('#/author/AT/drafts/DRAFT-0004');
  });

  it('marks the lines of the validation issues in the text and goes to one', async () => {
    const check = fixtureCheck({ state: 'invalid', validations: [{ state: 'invalid', version: 'R4', igs: [], warnings: [], issues: [{ severity: 'error', message: 'bad date', line: 3, col: 9 }] }] });
    const { element } = await open({ checkFixture: vi.fn().mockResolvedValue(check) });
    const editor = find(element, 'wb-editor') as HTMLElement & { markers: { line: number }[] };

    expect(editor.markers.map((m) => m.line)).toEqual([3]);
    (find(element, 'button.link') as HTMLButtonElement).click();
    await flush(element);

    expect(revealed).toEqual([{ line: 3, col: 9 }]);
  });

  it('cannot save a fixture of a file that is not writable', async () => {
    const { element } = await open({}, { doc: { file: 'Patient-p1.json', text: TEXT, format: 'json', writable: false } });

    expect(button(element, 'button.save').disabled).toBe(true);
    expect(textOf(find(element, '.read-only') as HTMLElement)).toContain('outside the workspace');
  });

  it('in a suite outside the workspace: checks, but the save, the name, the replace and the expectation are off, with the reason', async () => {
    const replaceFixture = vi.fn();
    const setFixtureExpectation = vi.fn();
    const { element, api } = await open({ replaceFixture, setFixtureExpectation }, { writable: false, existing: ['Patient-p1.json'] });

    expect(api.checkFixture).toHaveBeenCalledTimes(1);
    expect(textOf(find(element, '.read-only') as HTMLElement)).toContain('outside the workspace');
    expect(textOf(find(element, '.why-off') as HTMLElement)).toContain('outside the workspace');
    expect(button(element, 'button.save').disabled).toBe(true);
    expect(button(element, 'button.save').title).toContain('outside the workspace');
    expect(find<HTMLInputElement>(element, 'input.name')?.disabled).toBe(true);
    expect(find<HTMLInputElement>(element, 'input.replace')?.disabled).toBe(true);

    choose(find<HTMLSelectElement>(element, 'select.expectation-select') as HTMLSelectElement, 'invalid');
    await flush(element);
    typeInto(find<HTMLInputElement>(element, 'input.reason') as HTMLInputElement, 'negative');
    await vi.advanceTimersByTimeAsync(500);
    await flush(element);
    expect(api.checkFixture).toHaveBeenLastCalledWith('AT', expect.objectContaining({ expectation: 'invalid' }));
    expect(button(element, 'button.save').disabled).toBe(true);
    expect(replaceFixture).not.toHaveBeenCalled();
    expect(setFixtureExpectation).not.toHaveBeenCalled();
  });

  it('in a suite outside the workspace, "Set only the expectation" of a file is off, and a text can be kept as a draft', async () => {
    const setFixtureExpectation = vi.fn();
    const keepDraft = vi.fn().mockResolvedValue({ id: 'DRAFT-0011' });
    const { element } = await open({ setFixtureExpectation, keepDraft }, { writable: false, doc: { file: 'Patient-p1.json', text: TEXT, format: 'json', writable: true } });

    choose(find<HTMLSelectElement>(element, 'select.expectation-select') as HTMLSelectElement, 'invalid');
    await flush(element);
    typeInto(find<HTMLInputElement>(element, 'input.reason') as HTMLInputElement, 'negative');
    await flush(element);
    const set = button(element, 'button.set-expectation');
    expect(set.disabled).toBe(true);
    expect(set.title).toContain('outside the workspace');
    set.click();
    button(element, 'button.keep').click();
    await flush(element);

    expect(setFixtureExpectation).not.toHaveBeenCalled();
    expect(keepDraft).toHaveBeenCalledExactlyOnceWith({ suite: 'AT', label: 'Patient-p1.json', artifacts: [{ kind: 'fixture', name: 'Patient-p1.json', content: TEXT, expectation: 'invalid', reason: 'negative' }] });
  });

  it('a suite below the workspace has no note and everything that writes on', async () => {
    const { element } = await open({}, { writable: true, doc: { file: 'Patient-p1.json', text: TEXT, format: 'json', writable: true } });

    expect(find(element, '.read-only')).toBeUndefined();
    expect(find(element, '.why-off')).toBeUndefined();
    expect(button(element, 'button.save').disabled).toBe(false);
    expect(button(element, 'button.set-expectation').disabled).toBe(false);
  });

  it('shows any other refusal of a write as the error it is, and does not turn the editor read-only', async () => {
    const problem = { type: 'urn:testrunner:problem:path-outside-workspace', title: 'x', status: 400, detail: 'The suite is outside the workspace' };
    const { element } = await open({ addFixture: vi.fn().mockRejectedValue(new ApiError(400, problem)) });

    button(element, 'button.save').click();
    await flush(element);

    expect(find(element, '.read-only')).toBeUndefined();
    expect(button(element, 'button.save').disabled).toBe(false);
    expect(textOf(find(element, 'wb-problem') as HTMLElement)).toContain('The suite is outside the workspace');
  });
});
