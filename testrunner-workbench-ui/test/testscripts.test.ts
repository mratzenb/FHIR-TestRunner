import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from '../src/api/client';
import type { CheckedTestScript, SavedTestScript, TestScriptEntry, ValidationView } from '../src/api/types';
import type { WbTestScriptEdit } from '../src/ui/testscript-edit';
import type { WbTestScripts } from '../src/ui/testscripts';
import { revealed } from './editor-mock';
import { deferred, fakeApi, find, findAll, flush, mount, textOf, tick, typeInto } from './helpers';

vi.mock('../src/ui/editor', async () => await import('./editor-mock'));
await import('../src/ui/testscript-edit');
await import('../src/ui/testscripts');

const TEXT = '{"resourceType":"TestScript","name":"Read"}';

function checked(change: Partial<CheckedTestScript> = {}): CheckedTestScript {
  return { state: 'ok', format: 'json', tests: 1, destinations: [], readWarnings: [], problems: [], warnings: [], fixtures: [], profiles: [], exists: false, name: 'Read', version: 'R4', suggestedName: 'TestScript-read.json', ...change };
}

function validation(state: ValidationView['state'], change: Partial<ValidationView> = {}): ValidationView {
  return { state, version: 'R4', igs: [], issues: [], warnings: [], ...change };
}

function typeText(element: HTMLElement, text: string): void {
  (find(element, 'wb-editor') as HTMLElement).dispatchEvent(new CustomEvent('editor-change', { detail: text, bubbles: true }));
}

describe('wb-testscript-edit', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    revealed.length = 0;
  });
  afterEach(() => {
    vi.useRealTimers();
    document.body.innerHTML = '';
  });

  async function open(methods: Record<string, unknown> = {}, props: Partial<WbTestScriptEdit> = {}) {
    const api = { checkTestScript: vi.fn().mockResolvedValue(checked()), listValidators: vi.fn().mockResolvedValue([{ id: 'local', name: 'Local R4', mode: 'attach', igs: [], allowRemote: false, builtIn: false, problems: [] }]), ...methods };
    const element = mount<WbTestScriptEdit>('wb-testscript-edit', { api: fakeApi(api), suite: 'AT', doc: { text: TEXT, format: 'json', writable: true }, existing: [], ...props });
    await flush(element);
    return { element, api };
  }

  const button = (element: HTMLElement, selector: string) => find<HTMLButtonElement>(element, selector) as HTMLButtonElement;

  it('checks the text it opens with, and shows the problems panel', async () => {
    const check = checked({ state: 'problems', problems: ["Test 'read', action 2: an assertion needs an operation before it"] });
    const { element, api } = await open({ checkTestScript: vi.fn().mockResolvedValue(check) });

    expect(api.checkTestScript).toHaveBeenCalledExactlyOnceWith('AT', { text: TEXT, file: undefined });
    expect(textOf(find(element, 'wb-check-panel') as HTMLElement)).toContain("Test 'read', action 2: an assertion needs an operation before it");
  });

  it('checks once the typing has paused for 500 ms, with the text, and the name of the file it is edited as', async () => {
    const { element, api } = await open({}, { doc: { file: 'TestScript-read.json', text: TEXT, format: 'json', writable: true } });
    api.checkTestScript.mockClear();

    typeText(element, '{"a":1}');
    typeText(element, '{"a":12}');
    await vi.advanceTimersByTimeAsync(400);
    expect(api.checkTestScript).not.toHaveBeenCalled();
    await vi.advanceTimersByTimeAsync(150);
    await flush(element);

    expect(api.checkTestScript).toHaveBeenCalledExactlyOnceWith('AT', { text: '{"a":12}', file: 'TestScript-read.json' });
  });

  it('never lets the answer to an earlier text replace the one on the screen', async () => {
    const first = deferred<CheckedTestScript>();
    const checkTestScript = vi.fn().mockReturnValueOnce(Promise.resolve(checked())).mockReturnValueOnce(first.promise).mockResolvedValueOnce(checked({ name: 'NEWER' }));
    const { element } = await open({ checkTestScript });

    typeText(element, 'first');
    await vi.advanceTimersByTimeAsync(500);
    typeText(element, 'second');
    await vi.advanceTimersByTimeAsync(500);
    await flush(element);
    first.resolve(checked({ name: 'OLDER' }));
    await flush(element);

    expect(textOf(find(element, 'wb-check-panel') as HTMLElement)).toContain('NEWER');
    expect(textOf(find(element, 'wb-check-panel') as HTMLElement)).not.toContain('OLDER');
  });

  it('shows a validation that could not be done as not validated, never as valid', async () => {
    const validateTestScript = vi.fn().mockResolvedValue(validation('not-validated', { reason: 'no validator for R5' }));
    const { element } = await open({ validateTestScript });

    button(element, 'button.validate').click();
    await flush(element);

    expect(validateTestScript).toHaveBeenCalledExactlyOnceWith('AT', { text: TEXT, file: undefined, validatorId: undefined });
    const pill = find(find(element, 'wb-validation') as HTMLElement, '.pill') as HTMLElement;
    expect(pill.textContent).toBe('not validated');
    expect(pill.classList.contains('ok')).toBe(false);
    expect(textOf(find(element, 'wb-validation') as HTMLElement)).toContain('no validator for R5');
  });

  it('validates with the validator that was chosen', async () => {
    const validateTestScript = vi.fn().mockResolvedValue(validation('valid'));
    const { element } = await open({ validateTestScript });
    const select = find<HTMLSelectElement>(element, 'select') as HTMLSelectElement;

    select.value = 'local';
    select.dispatchEvent(new Event('change'));
    await flush(element);
    button(element, 'button.validate').click();
    await flush(element);

    expect(validateTestScript).toHaveBeenCalledWith('AT', expect.objectContaining({ validatorId: 'local' }));
  });

  it('marks the lines of the issues in the text, and goes to the one that was clicked', async () => {
    const issues = [
      { severity: 'error' as const, message: 'Missing status', line: 5, col: 3 },
      { severity: 'warning' as const, message: 'Consider', line: 9 },
    ];
    const { element } = await open({ validateTestScript: vi.fn().mockResolvedValue(validation('invalid', { issues })) });

    button(element, 'button.validate').click();
    await flush(element);
    const editor = find(element, 'wb-editor') as HTMLElement & { markers: { line: number; severity: string; active?: boolean }[] };
    expect(editor.markers.map((m) => [m.line, m.severity])).toEqual([[5, 'error'], [9, 'warning']]);

    const links = findAll<HTMLButtonElement>(element, 'button.link');
    expect(links.map((l) => l.textContent)).toEqual(['5:3', '9']);
    links[0]?.click();
    await flush(element);

    expect(revealed).toEqual([{ line: 5, col: 3 }]);
    expect(editor.markers.map((m) => m.active)).toEqual([true, false]);
  });

  it('forgets what validation said about a text once the text changes', async () => {
    const { element } = await open({ validateTestScript: vi.fn().mockResolvedValue(validation('valid')) });
    button(element, 'button.validate').click();
    await flush(element);
    expect(find(find(element, 'wb-validation') as HTMLElement, '.pill')).toBeDefined();

    typeText(element, '{"changed":true}');
    await flush(element);

    expect(find(find(element, 'wb-validation') as HTMLElement, '.pill')).toBeUndefined();
  });

  it('adds a new TestScript under the name the check suggested, and says "saved, not validated" when it was', async () => {
    const saved: SavedTestScript = { file: 'TestScript-read.json', check: checked(), validation: validation('not-validated', { reason: 'no validator' }) };
    const addTestScript = vi.fn().mockResolvedValue(saved);
    const { element } = await open({ addTestScript });

    expect((find(element, 'input.name') as HTMLInputElement).value).toBe('TestScript-read.json');
    button(element, 'button.save').click();
    await flush(element);

    expect(addTestScript).toHaveBeenCalledExactlyOnceWith('AT', { name: 'TestScript-read.json', text: TEXT, replace: false });
    const box = find(element, '.box.saved') as HTMLElement;
    expect(textOf(box)).toContain('Saved TestScript-read.json');
    expect(find(box, '.pill')?.textContent).toBe('saved, not validated');
    expect(find(box, '.pill')?.classList.contains('warn')).toBe(true);
    expect(textOf(box)).toContain('nothing says it is valid');
  });

  it('says "saved, valid" only for what the API said is valid', async () => {
    const { element } = await open({ addTestScript: vi.fn().mockResolvedValue({ file: 'TestScript-read.json', check: checked(), validation: validation('valid') }) });

    button(element, 'button.save').click();
    await flush(element);

    expect(find(find(element, '.box.saved') as HTMLElement, '.pill')?.textContent).toBe('saved, valid');
  });

  it('wants a name TestScript-<name>.json|xml and does not save under another', async () => {
    const { element } = await open();
    const name = find<HTMLInputElement>(element, 'input.name') as HTMLInputElement;

    typeInto(name, 'read.json');
    await flush(element);

    expect(button(element, 'button.save').disabled).toBe(true);
    expect(textOf(element)).toContain('TestScript-<name>.json');
  });

  it('offers "replace" only for a name that exists, and saves over it only when ticked', async () => {
    const addTestScript = vi.fn().mockResolvedValue({ file: 'TestScript-read.json', check: checked(), validation: validation('valid') });
    const { element } = await open({ addTestScript }, { existing: ['TestScript-read.json'] });

    expect(find(element, 'input.replace')).toBeDefined();
    expect(button(element, 'button.save').disabled).toBe(true);
    tick(find<HTMLInputElement>(element, 'input.replace') as HTMLInputElement);
    await flush(element);
    button(element, 'button.save').click();
    await flush(element);

    expect(addTestScript).toHaveBeenCalledExactlyOnceWith('AT', { name: 'TestScript-read.json', text: TEXT, replace: true });
  });

  it('stops offering "replace" when the name is changed to a free one', async () => {
    const { element } = await open({}, { existing: ['TestScript-read.json'] });
    expect(find(element, 'input.replace')).toBeDefined();

    typeInto(find<HTMLInputElement>(element, 'input.name') as HTMLInputElement, 'TestScript-other.json');
    await flush(element);

    expect(find(element, 'input.replace')).toBeUndefined();
    expect(button(element, 'button.save').disabled).toBe(false);
  });

  it('does not offer "replace" when the name is free', async () => {
    const { element } = await open({}, { existing: ['TestScript-other.json'] });

    expect(find(element, 'input.replace')).toBeUndefined();
  });

  it('replaces the file when it edits one of the suite', async () => {
    const replaceTestScript = vi.fn().mockResolvedValue({ file: 'TestScript-read.json', check: checked(), validation: validation('valid') });
    const { element } = await open({ replaceTestScript }, { doc: { file: 'TestScript-read.json', text: TEXT, format: 'json', writable: true } });

    expect(find(element, 'input.name')).toBeUndefined();
    typeText(element, `${TEXT} `);
    button(element, 'button.save').click();
    await flush(element);

    expect(replaceTestScript).toHaveBeenCalledExactlyOnceWith('AT', 'TestScript-read.json', { name: 'TestScript-read.json', text: `${TEXT} `, replace: false });
  });

  it('shows every problem of a refused save and keeps the text as a draft on request', async () => {
    const problem = { type: 'urn:testrunner:problem:check-failed', title: 'x', status: 422, detail: 'x', problems: ["Test 'read', action 2: no operation", 'Fixture "p" is missing'] };
    const keepDraft = vi.fn().mockResolvedValue({ id: 'DRAFT-0009' });
    const { element } = await open({ addTestScript: vi.fn().mockRejectedValue(new ApiError(422, problem)), keepDraft });

    button(element, 'button.save').click();
    await flush(element);
    const text = textOf(find(element, 'wb-problem') as HTMLElement);
    expect(text).toContain("Test 'read', action 2: no operation");
    expect(text).toContain('Fixture "p" is missing');
    expect(find(element, '.box.saved')).toBeUndefined();

    button(element, 'button.keep').click();
    await flush(element);

    expect(keepDraft).toHaveBeenCalledExactlyOnceWith({ suite: 'AT', label: 'TestScript-read.json', artifacts: [{ kind: 'testscript', name: 'TestScript-read.json', content: TEXT }] });
    expect(find<HTMLAnchorElement>(element, '.kept a')?.getAttribute('href')).toBe('#/author/AT/drafts/DRAFT-0009');
  });

  it('cannot save a file that is not writable and says why', async () => {
    const { element } = await open({}, { doc: { file: 'TestScript-read.json', text: TEXT, format: 'json', writable: false } });

    expect(button(element, 'button.save').disabled).toBe(true);
    expect(textOf(find(element, '.read-only') as HTMLElement)).toContain('outside the workspace');
  });

  it('in a suite outside the workspace: reads, checks and validates, but every control that writes is off, with the reason', async () => {
    const replaceTestScript = vi.fn();
    const validateTestScript = vi.fn().mockResolvedValue(validation('valid'));
    const { element, api } = await open({ replaceTestScript, validateTestScript }, { writable: false, doc: { file: 'TestScript-read.json', text: TEXT, format: 'json', writable: true } });

    expect(api.checkTestScript).toHaveBeenCalledTimes(1);
    expect(textOf(find(element, '.read-only') as HTMLElement)).toContain('outside the workspace');
    const save = button(element, 'button.save');
    expect(save.disabled).toBe(true);
    expect(save.title).toContain('outside the workspace');
    expect(textOf(find(element, '.why-off') as HTMLElement)).toContain('outside the workspace');
    save.click();
    await flush(element);
    expect(replaceTestScript).not.toHaveBeenCalled();

    typeText(element, `${TEXT} `);
    await vi.advanceTimersByTimeAsync(500);
    await flush(element);
    expect(api.checkTestScript).toHaveBeenCalledTimes(2);
    button(element, 'button.validate').click();
    await flush(element);
    expect(validateTestScript).toHaveBeenCalledTimes(1);
    expect(button(element, 'button.save').disabled).toBe(true);
  });

  it('in a suite outside the workspace, a text can still be kept as a draft', async () => {
    const keepDraft = vi.fn().mockResolvedValue({ id: 'DRAFT-0010' });
    const { element } = await open({ keepDraft }, { writable: false, doc: { file: 'TestScript-read.json', text: TEXT, format: 'json', writable: true } });

    button(element, 'button.keep').click();
    await flush(element);

    expect(keepDraft).toHaveBeenCalledExactlyOnceWith({ suite: 'AT', label: 'TestScript-read.json', artifacts: [{ kind: 'testscript', name: 'TestScript-read.json', content: TEXT }] });
    expect(find<HTMLAnchorElement>(element, '.kept a')?.getAttribute('href')).toBe('#/author/AT/drafts/DRAFT-0010');
  });

  it('a suite that can be written has no note and no switched-off control', async () => {
    const { element } = await open({}, { writable: true });

    expect(find(element, '.read-only')).toBeUndefined();
    expect(find(element, '.why-off')).toBeUndefined();
    expect(find(element, 'button.keep')).toBeUndefined();
    expect(button(element, 'button.save').disabled).toBe(false);
  });

  it('shows any other refusal of a write as the error it is, and does not turn the editor read-only', async () => {
    const problem = { type: 'urn:testrunner:problem:path-outside-workspace', title: 'x', status: 400, detail: 'The suite is outside the workspace' };
    const { element } = await open({ addTestScript: vi.fn().mockRejectedValue(new ApiError(400, problem)) });

    button(element, 'button.save').click();
    await flush(element);

    expect(find(element, '.read-only')).toBeUndefined();
    expect(button(element, 'button.save').disabled).toBe(false);
    expect(textOf(find(element, 'wb-problem') as HTMLElement)).toContain('The suite is outside the workspace');
  });

  it('does not check an empty text', async () => {
    const { element, api } = await open({}, { doc: { text: '', format: 'json', writable: true } });

    expect(api.checkTestScript).not.toHaveBeenCalled();
    expect(button(element, 'button.validate').disabled).toBe(true);
    expect(button(element, 'button.save').disabled).toBe(true);
  });
});

describe('wb-testscripts', () => {
  afterEach(() => (document.body.innerHTML = ''));

  const entries: TestScriptEntry[] = [
    { file: 'TestScript-read.json', state: 'ok', name: 'Read', version: 'R4', tests: 2, destinations: [], problems: 0, warnings: 1, size: 100, modified: '2026-12-23T10:00:00Z' },
    { file: 'TestScript-bad.json', state: 'problems', name: 'Bad', version: 'R4', tests: 1, destinations: [], problems: 2, warnings: 0, message: "Test 'x': no operation", size: 100, modified: '2026-12-23T10:00:00Z' },
    { file: 'TestScript-broken.xml', state: 'unreadable', tests: 0, destinations: [], problems: 1, warnings: 0, message: 'Not a TestScript', size: 5, modified: '2026-12-23T10:00:00Z' },
  ];

  async function open(extra: Record<string, unknown> = {}, props: Partial<WbTestScripts> = {}) {
    const methods = { listTestScripts: vi.fn().mockResolvedValue(entries), listValidators: vi.fn().mockResolvedValue([]), checkTestScript: vi.fn().mockResolvedValue(checked()), ...extra };
    const element = mount<WbTestScripts>('wb-testscripts', { api: fakeApi(methods), suite: 'AT', ...props });
    await flush(element);
    return { element, methods };
  }

  it('lists the files with their state, name, version, tests and first problem – and says nothing about validation', async () => {
    const { element, methods } = await open();

    expect(methods.listTestScripts).toHaveBeenCalledWith('AT');
    const rows = findAll(element, 'tbody tr');
    expect(rows.map((r) => r.querySelector('.pill')?.textContent)).toEqual(['ok', 'problems', 'unreadable']);
    expect(rows.map((r) => r.querySelector('.pill')?.classList.contains('ok'))).toEqual([true, false, false]);
    expect(textOf(rows[0] as HTMLElement)).toContain('TestScript-read.json');
    expect(textOf(rows[0] as HTMLElement)).toContain('1 warning');
    expect(textOf(rows[1] as HTMLElement)).toContain("Test 'x': no operation");
    expect(textOf(rows[1] as HTMLElement)).toContain('2 problems');
    expect(textOf(element).toLowerCase()).not.toContain('validated');
  });

  it('says which TestScripts address several servers, by their destinations', async () => {
    const several = { ...(entries[0] as TestScriptEntry), file: 'TestScript-both.json', destinations: [1, 2] };
    const { element } = await open({ listTestScripts: vi.fn().mockResolvedValue([several, entries[0]]) });

    const rows = findAll(element, 'tbody tr');

    expect(textOf(rows[0] as HTMLElement)).toContain('2 servers: destinations 1, 2');
    expect(textOf(rows[1] as HTMLElement)).not.toContain('servers');
  });

  it('opens a file in the editor with its text', async () => {
    const getTestScript = vi.fn().mockResolvedValue({ file: 'TestScript-read.json', format: 'json', text: TEXT, size: 1, modified: '2026-12-23T10:00:00Z', writable: true });
    const { element } = await open({ getTestScript });

    (findAll(element, 'button.open')[0] as HTMLButtonElement).click();
    await flush(element);

    expect(getTestScript).toHaveBeenCalledExactlyOnceWith('AT', 'TestScript-read.json');
    const editor = find<WbTestScriptEdit>(element, 'wb-testscript-edit') as WbTestScriptEdit;
    expect(editor.doc).toEqual({ file: 'TestScript-read.json', text: TEXT, format: 'json', writable: true });
    expect(textOf(editor)).toContain('TestScript TestScript-read.json');
  });

  it('opens the editor on empty text for a new TestScript', async () => {
    const { element } = await open();

    (find(element, 'button.new') as HTMLButtonElement).click();
    await flush(element);

    expect(find<WbTestScriptEdit>(element, 'wb-testscript-edit')?.doc).toEqual({ text: '', format: 'json', writable: true });
    expect(textOf(find(element, 'wb-testscript-edit') as HTMLElement)).toContain('New TestScript');
  });

  it('takes the text of a file of the workspace into the editor, with its name', async () => {
    const workspaceFile = vi.fn().mockResolvedValue({ path: 'in/TestScript-imported.json', name: 'TestScript-imported.json', format: 'json', text: TEXT });
    const { element } = await open({ workspaceFile });

    typeInto(find<HTMLInputElement>(element, 'input.path') as HTMLInputElement, ' in/TestScript-imported.json ');
    await flush(element);
    (find(element, 'button.from-workspace') as HTMLButtonElement).click();
    await flush(element);

    expect(workspaceFile).toHaveBeenCalledExactlyOnceWith('in/TestScript-imported.json');
    const editor = find<WbTestScriptEdit>(element, 'wb-testscript-edit') as WbTestScriptEdit;
    expect(editor.doc).toMatchObject({ text: TEXT, importedName: 'TestScript-imported.json' });
    expect((find(editor, 'input.name') as HTMLInputElement).value).toBe('TestScript-imported.json');
  });

  it('shows what the workbench said when a path is outside the workspace', async () => {
    const problem = { type: 'urn:testrunner:problem:path-outside-workspace', title: 'x', status: 400, detail: 'Outside the workspace: ../secret.json' };
    const { element } = await open({ workspaceFile: vi.fn().mockRejectedValue(new ApiError(400, problem)) });

    typeInto(find<HTMLInputElement>(element, 'input.path') as HTMLInputElement, '../secret.json');
    await flush(element);
    (find(element, 'button.from-workspace') as HTMLButtonElement).click();
    await flush(element);

    expect(textOf(find(element, 'wb-import') as HTMLElement)).toContain('Outside the workspace: ../secret.json');
    expect(find(element, 'wb-testscript-edit')).toBeUndefined();
  });

  it('takes an uploaded file into the editor as text', async () => {
    const { element } = await open();
    const input = find<HTMLInputElement>(element, 'input[type=file]') as HTMLInputElement;
    const file = new File([TEXT], 'TestScript-uploaded.json', { type: 'application/json' });
    Object.defineProperty(input, 'files', { value: [file], configurable: true });

    input.dispatchEvent(new Event('change', { bubbles: true }));
    await vi.waitFor(() => expect(find(element, 'wb-testscript-edit')).toBeDefined());
    await flush(element);

    expect(find<WbTestScriptEdit>(element, 'wb-testscript-edit')?.doc).toMatchObject({ text: TEXT, importedName: 'TestScript-uploaded.json', format: 'json' });
  });

  it('deletes a file after a confirm, and not without it', async () => {
    const deleteTestScript = vi.fn().mockResolvedValue(undefined);
    const confirm = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true);
    const { element, methods } = await open({ deleteTestScript });
    const remove = () => (findAll(element, 'button.danger')[1] as HTMLButtonElement).click();

    remove();
    await flush(element);
    expect(deleteTestScript).not.toHaveBeenCalled();
    remove();
    await flush(element);

    expect(deleteTestScript).toHaveBeenCalledExactlyOnceWith('AT', 'TestScript-bad.json');
    expect(methods.listTestScripts).toHaveBeenCalledTimes(2);
    confirm.mockRestore();
  });

  it('shows a suite that cannot be read as the workbench said it', async () => {
    const problem = { type: 'urn:testrunner:problem:not-found', title: 'x', status: 404, detail: 'No suite Nope' };
    const { element } = await open({ listTestScripts: vi.fn().mockRejectedValue(new ApiError(404, problem)) });

    expect(textOf(element)).toContain('No suite Nope');
  });

  it('in a suite below the workspace, every control that writes is on', async () => {
    const { element } = await open({}, { writable: true });

    expect(find(element, '.read-only')).toBeUndefined();
    expect((find(element, 'button.new') as HTMLButtonElement).disabled).toBe(false);
    expect(findAll<HTMLButtonElement>(element, 'button.danger').map((b) => b.disabled)).toEqual([false, false, false]);
    expect(find<HTMLInputElement>(element, 'input[type=file]')?.disabled).toBe(false);
    expect(find<HTMLInputElement>(element, 'input.path')?.disabled).toBe(false);
  });

  it('in a suite outside the workspace, switches off adding, importing and deleting – and says why – but still reads', async () => {
    const getTestScript = vi.fn().mockResolvedValue({ file: 'TestScript-read.json', format: 'json', text: TEXT, size: 1, modified: '2026-12-23T10:00:00Z', writable: false });
    const deleteTestScript = vi.fn();
    const workspaceFile = vi.fn();
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(true);
    const { element } = await open({ getTestScript, deleteTestScript, workspaceFile }, { writable: false });

    expect(textOf(find(element, '.read-only') as HTMLElement)).toContain('outside the workspace');
    const add = find<HTMLButtonElement>(element, 'button.new') as HTMLButtonElement;
    expect(add.disabled).toBe(true);
    expect(add.title).toContain('outside the workspace');
    expect(textOf(find(element, '.why-off') as HTMLElement)).toContain('outside the workspace');
    expect(findAll<HTMLButtonElement>(element, 'button.danger').map((b) => b.disabled)).toEqual([true, true, true]);
    expect(find<HTMLInputElement>(element, 'input[type=file]')?.disabled).toBe(true);
    expect(find<HTMLInputElement>(element, 'input.path')?.disabled).toBe(true);
    expect(find<HTMLButtonElement>(element, 'button.from-workspace')?.disabled).toBe(true);

    add.click();
    findAll<HTMLButtonElement>(element, 'button.danger')[0]?.click();
    typeInto(find<HTMLInputElement>(element, 'input.path') as HTMLInputElement, 'in/a.json');
    find<HTMLButtonElement>(element, 'button.from-workspace')?.click();
    await flush(element);
    expect(find(element, 'wb-testscript-edit')).toBeUndefined();
    expect(deleteTestScript).not.toHaveBeenCalled();
    expect(workspaceFile).not.toHaveBeenCalled();

    // a file can still be opened, and the editor it opens in is read only as well
    (findAll(element, 'button.open')[0] as HTMLButtonElement).click();
    await flush(element);
    const editor = find<WbTestScriptEdit>(element, 'wb-testscript-edit') as WbTestScriptEdit;
    expect(editor.writable).toBe(false);
    expect((find(editor, 'button.save') as HTMLButtonElement).disabled).toBe(true);
    expect((find(editor, 'button.validate') as HTMLButtonElement).disabled).toBe(false);
    confirm.mockRestore();
  });
});
