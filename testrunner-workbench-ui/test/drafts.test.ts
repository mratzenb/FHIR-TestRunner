import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from '../src/api/client';
import type { ArtifactView, DraftSummary, DraftView, SavedDraft } from '../src/api/types';
import type { WbDraft } from '../src/ui/draft';
import type { WbDraftSave } from '../src/ui/draft-save';
import type { WbDrafts } from '../src/ui/drafts';
import { revealed } from './editor-mock';
import { fakeApi, find, findAll, flush, mount, textOf, tick, typeInto, choose } from './helpers';

vi.mock('../src/ui/editor', async () => await import('./editor-mock'));
await import('../src/ui/draft');
await import('../src/ui/draft-save');
await import('../src/ui/drafts');

const validation = (state: 'valid' | 'invalid' | 'not-validated') => ({ state, version: 'R4', igs: [], issues: [], warnings: [] });

function artifact(id: string, kind: ArtifactView['kind'], name: string, change: Partial<ArtifactView> = {}): ArtifactView {
  return { id, kind, name, version: 'R4', format: 'json', content: '{"a":1}', expectation: 'valid', notes: [], exists: false, savable: true, reasons: [], ...change };
}

function draft(change: Partial<DraftView> = {}): DraftView {
  return {
    id: 'DRAFT-0001', suite: 'AT', generator: 'exchange', generatorVersion: '1.0', label: 'Read Patient', version: 'R4', createdAt: '2026-12-23T10:00:00Z', options: { assertions: 'status', fixtureSource: 'auto' },
    seed: 7, target: 'exchange REQ-0007', notes: ['The server-assigned meta was dropped'], savedFiles: [],
    artifacts: [
      artifact('a1', 'testscript', 'TestScript-read.json', { validation: validation('valid'), notes: ['No variable was needed'] }),
      artifact('a2', 'fixture', 'Patient-p1.json', { exists: true, nameNote: 'Renamed: Patient-p1.json existed' }),
      artifact('a3', 'fixture', 'Observation-o1.json', { savable: false, reasons: ['It is invalid and meant to be valid'] }),
    ],
    ...change,
  };
}

describe('wb-draft-save', () => {
  afterEach(() => (document.body.innerHTML = ''));

  async function open(value: DraftView, saveDraft = vi.fn()) {
    const element = mount<WbDraftSave>('wb-draft-save', { api: fakeApi({ saveDraft }), draft: value });
    await flush(element);
    return { element, saveDraft };
  }

  const confirm = (element: WbDraftSave) => find<HTMLButtonElement>(element, 'button.confirm') as HTMLButtonElement;
  const clean = (): DraftView => draft({ artifacts: [artifact('a1', 'testscript', 'TestScript-read.json'), artifact('a2', 'fixture', 'Patient-p1.json', { exists: true })] });

  it('lists the files that will be written, fixtures first, each with its state', async () => {
    const { element } = await open(draft());

    const rows = findAll(element, 'tr.planned');
    expect(rows.map((r) => r.querySelector('td')?.textContent)).toEqual(['Patient-p1.json', 'Observation-o1.json', 'TestScript-read.json']);
    expect(textOf(rows[2] as HTMLElement)).toContain('valid');
    expect(textOf(rows[0] as HTMLElement)).toContain('not validated');
    expect(rows[0]?.querySelector('.pill.warn')?.textContent).toBe('not validated');
    expect(textOf(rows[1] as HTMLElement)).toContain('cannot be saved');
    expect(textOf(rows[1] as HTMLElement)).toContain('It is invalid and meant to be valid');
  });

  it('offers "replace this file" only for a name that exists, and overwrites nothing unless it is ticked', async () => {
    const { element, saveDraft } = await open(clean());

    const boxes = findAll<HTMLInputElement>(element, 'input.replace');
    expect(boxes).toHaveLength(1);
    expect(boxes[0]?.checked).toBe(false);
    expect(textOf(element)).toContain('would be overwritten');
    expect(confirm(element).disabled).toBe(true);
    confirm(element).click();
    await flush(element);
    expect(saveDraft).not.toHaveBeenCalled();

    tick(boxes[0] as HTMLInputElement);
    await flush(element);
    expect(confirm(element).disabled).toBe(false);
    expect(textOf(element)).not.toContain('would be overwritten');
  });

  it('cannot be confirmed while an artifact cannot be saved', async () => {
    const { element } = await open(draft());
    tick(find<HTMLInputElement>(element, 'input.replace') as HTMLInputElement);
    await flush(element);

    expect(confirm(element).disabled).toBe(true);
  });

  it('saves with the names that were ticked, and shows the files that were written, fixtures first, and that the draft is kept', async () => {
    const value = clean();
    const saved: SavedDraft = {
      draft: { ...value, savedAt: '2026-12-23T11:00:00Z', savedFiles: ['Patient-p1.json', 'TestScript-read.json'] },
      files: [
        { artifact: 'a1', kind: 'testscript', file: 'TestScript-read.json', replaced: false },
        { artifact: 'a2', kind: 'fixture', file: 'Patient-p1.json', replaced: true },
      ],
    };
    const { element, saveDraft } = await open(value, vi.fn().mockResolvedValue(saved));
    const savedEvents: SavedDraft[] = [];
    element.addEventListener('saved', (e) => savedEvents.push((e as CustomEvent<SavedDraft>).detail));

    tick(find<HTMLInputElement>(element, 'input.replace') as HTMLInputElement);
    await flush(element);
    confirm(element).click();
    await flush(element);

    expect(saveDraft).toHaveBeenCalledExactlyOnceWith('DRAFT-0001', { replace: ['Patient-p1.json'] });
    const items = findAll(element, '.saved-result li').map((li) => textOf(li));
    expect(items[0]).toContain('Patient-p1.json');
    expect(items[0]).toContain('replaced');
    expect(items[1]).toContain('TestScript-read.json');
    expect(items[1]).toContain('new');
    expect(textOf(element)).toContain('The draft is kept and marked as saved');
    expect(savedEvents).toHaveLength(1);
  });

  it('shows every problem of a refused save and writes nothing', async () => {
    const problem = { type: 'urn:testrunner:problem:check-failed', title: 'x', status: 422, detail: 'a; b', problems: ['TestScript-read.json: Test 1: no operation', 'Patient-p1.json is invalid'] };
    const { element } = await open(clean(), vi.fn().mockRejectedValue(new ApiError(422, problem)));
    tick(find<HTMLInputElement>(element, 'input.replace') as HTMLInputElement);
    await flush(element);

    confirm(element).click();
    await flush(element);

    const text = textOf(element);
    expect(text).toContain('TestScript-read.json: Test 1: no operation');
    expect(text).toContain('Patient-p1.json is invalid');
    expect(find(element, '.saved-result')).toBeUndefined();
  });

  it('shows a conflict (409) that names the file that would have been overwritten', async () => {
    const problem = { type: 'urn:testrunner:problem:conflict', title: 'x', status: 409, detail: 'x', problems: ['TestScript-read.json exists'] };
    const { element } = await open(clean(), vi.fn().mockRejectedValue(new ApiError(409, problem)));
    tick(find<HTMLInputElement>(element, 'input.replace') as HTMLInputElement);
    await flush(element);

    confirm(element).click();
    await flush(element);

    expect(textOf(element)).toContain('TestScript-read.json exists');
  });
});

describe('wb-draft', () => {
  afterEach(() => (document.body.innerHTML = ''));

  async function open(extra: Record<string, unknown> = {}, value: DraftView = draft()) {
    const methods = { getDraft: vi.fn().mockResolvedValue(value), ...extra };
    const element = mount<WbDraft>('wb-draft', { api: fakeApi(methods), draftId: 'DRAFT-0001', suite: 'AT' });
    await flush(element);
    return { element, methods };
  }

  it('shows where the draft came from and each artifact with what the gates say', async () => {
    const { element } = await open();

    const provenance = textOf(find(element, 'table.provenance') as HTMLElement);
    expect(provenance).toContain('exchange 1.0');
    expect(provenance).toContain('R4');
    expect(provenance).toContain('exchange REQ-0007');
    expect(provenance).toContain('seed 7');
    expect(provenance).toContain('assertions: status');
    expect(provenance).toContain('The server-assigned meta was dropped');
    const cards = findAll(element, 'section.artifact');
    expect(cards).toHaveLength(3);
    expect((cards[0]?.querySelector('input.name') as HTMLInputElement).value).toBe('TestScript-read.json');
    expect(textOf(cards[0] as HTMLElement)).toContain('No variable was needed');
    expect(textOf(cards[1] as HTMLElement)).toContain('Renamed: Patient-p1.json existed');
    expect(textOf(cards[1] as HTMLElement)).toContain('exists in the suite');
    expect(textOf(cards[2] as HTMLElement)).toContain('cannot be saved');
    expect(textOf(cards[2] as HTMLElement)).toContain('It is invalid and meant to be valid');
  });

  it('says that a kept text is kept text', async () => {
    const { element } = await open({}, draft({ generator: 'manual' }));

    expect(textOf(find(element, 'table.provenance') as HTMLElement)).toContain('kept text');
  });

  it('reads the draft again with validation on request', async () => {
    const getDraft = vi.fn().mockResolvedValue(draft());
    const { element } = await open({ getDraft });
    expect(getDraft).toHaveBeenLastCalledWith('DRAFT-0001', false);

    (find(element, 'button.validate') as HTMLButtonElement).click();
    await flush(element);

    expect(getDraft).toHaveBeenLastCalledWith('DRAFT-0001', true);
  });

  it('renames an artifact in the draft', async () => {
    const updateDraftArtifact = vi.fn().mockResolvedValue(draft({ artifacts: [artifact('a1', 'testscript', 'TestScript-renamed.json')] }));
    const { element } = await open({ updateDraftArtifact });

    typeInto(find<HTMLInputElement>(element, 'input.name') as HTMLInputElement, 'TestScript-renamed.json');
    find<HTMLInputElement>(element, 'input.name')?.dispatchEvent(new Event('change'));
    await flush(element);

    expect(updateDraftArtifact).toHaveBeenCalledExactlyOnceWith('DRAFT-0001', 'a1', { name: 'TestScript-renamed.json' });
    expect(findAll(element, 'section.artifact')).toHaveLength(1);
  });

  it('applies an edit of the text, and a changed expectation with its reason', async () => {
    const updateDraftArtifact = vi.fn().mockResolvedValue(draft());
    const { element } = await open({ updateDraftArtifact });
    const cards = findAll(element, 'section.artifact');

    (cards[0]?.querySelector('button.toggle-editor') as HTMLButtonElement).click();
    await flush(element);
    const editor = find(cards[0] as HTMLElement, 'wb-editor') as HTMLElement;
    editor.dispatchEvent(new CustomEvent('editor-change', { detail: '{"edited":true}', bubbles: true }));
    await flush(element);
    (find(findAll(element, 'section.artifact')[0] as HTMLElement, 'button.apply') as HTMLButtonElement).click();
    await flush(element);
    expect(updateDraftArtifact).toHaveBeenLastCalledWith('DRAFT-0001', 'a1', { content: '{"edited":true}' });

    const second = findAll(element, 'section.artifact')[1] as HTMLElement;
    choose(second.querySelector('select') as HTMLSelectElement, 'invalid');
    await flush(element);
    const apply = find<HTMLButtonElement>(second, 'button.apply-expectation') as HTMLButtonElement;
    expect(apply.disabled).toBe(true);
    typeInto(find<HTMLInputElement>(second, 'input.reason') as HTMLInputElement, 'negative example');
    await flush(element);
    find<HTMLButtonElement>(findAll(element, 'section.artifact')[1] as HTMLElement, 'button.apply-expectation')?.click();
    await flush(element);

    expect(updateDraftArtifact).toHaveBeenLastCalledWith('DRAFT-0001', 'a2', { expectation: 'invalid', reason: 'negative example' });
  });

  it('goes to the line of an issue in the text of the artifact', async () => {
    revealed.length = 0;
    const issue = { severity: 'error' as const, message: 'bad', line: 4, col: 2 };
    const { element } = await open({}, draft({ artifacts: [artifact('a1', 'testscript', 'TestScript-read.json', { validation: { ...validation('invalid'), issues: [issue] } })] }));

    (find(element, 'button.link') as HTMLButtonElement).click();
    await flush(element);

    expect(find(element, 'wb-editor')).toBeDefined();
    expect(revealed).toEqual([{ line: 4, col: 2 }]);
  });

  it('shows a save as the confirmation of files, and keeps the draft marked as saved after it', async () => {
    const saveDraft = vi.fn().mockResolvedValue({ draft: draft({ savedAt: '2026-12-23T11:00:00Z', savedFiles: ['TestScript-read.json'] }), files: [{ artifact: 'a1', kind: 'testscript', file: 'TestScript-read.json', replaced: false }] });
    const value = draft({ artifacts: [artifact('a1', 'testscript', 'TestScript-read.json')] });
    const { element } = await open({ saveDraft }, value);

    (find(element, 'button.save-to-suite') as HTMLButtonElement).click();
    await flush(element);
    expect(find(element, 'wb-draft-save')).toBeDefined();
    (find(element, 'button.confirm') as HTMLButtonElement).click();
    await flush(element);

    expect(saveDraft).toHaveBeenCalledExactlyOnceWith('DRAFT-0001', { replace: [] });
    expect(textOf(element)).toContain('saved 2026-12-23T11:00:00Z');
  });

  it('deletes the draft after a confirm', async () => {
    const deleteDraft = vi.fn().mockResolvedValue(undefined);
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(true);
    const { element } = await open({ deleteDraft });
    const deleted = vi.fn();
    element.addEventListener('deleted', deleted);

    (find(element, 'button.danger') as HTMLButtonElement).click();
    await flush(element);

    expect(deleteDraft).toHaveBeenCalledExactlyOnceWith('DRAFT-0001');
    expect(deleted).toHaveBeenCalledTimes(1);
    confirm.mockRestore();
  });

  it('shows that a draft does not exist', async () => {
    const problem = { type: 'urn:testrunner:problem:not-found', title: 'x', status: 404, detail: 'No draft DRAFT-0001' };
    const { element } = await open({ getDraft: vi.fn().mockRejectedValue(new ApiError(404, problem)) });

    expect(textOf(element)).toContain('No draft DRAFT-0001');
  });
});

describe('wb-drafts', () => {
  afterEach(() => (document.body.innerHTML = ''));

  const summaries: DraftSummary[] = [
    { id: 'DRAFT-0002', suite: 'AT', generator: 'manual', label: 'kept', version: 'R4', createdAt: '2026-12-23T09:00:00Z', testScripts: 1, fixtures: 0 },
    { id: 'DRAFT-0001', suite: 'AT', generator: 'exchange', label: 'Read Patient', version: 'R4', createdAt: '2026-12-23T08:00:00Z', testScripts: 1, fixtures: 2, savedAt: '2026-12-23T08:30:00Z' },
  ];

  it('asks for the drafts of the suite and lists what the workbench answered, with their counts and whether they are saved', async () => {
    const listDrafts = vi.fn().mockResolvedValue(summaries);
    const element = mount<WbDrafts>('wb-drafts', { api: fakeApi({ listDrafts }), suite: 'AT' });
    await flush(element);

    expect(listDrafts).toHaveBeenCalledExactlyOnceWith('AT');
    const rows = findAll(element, 'tbody tr');
    expect(rows).toHaveLength(2);
    expect(textOf(rows[0] as HTMLElement)).toContain('kept text');
    expect(textOf(rows[1] as HTMLElement)).toContain('1 TestScript, 2 fixtures');
    expect(textOf(rows[1] as HTMLElement)).toContain('saved 2026-12-23T08:30:00Z');
    expect(textOf(rows[0] as HTMLElement)).toContain('not saved');
    expect(find<HTMLAnchorElement>(rows[1] as HTMLElement, 'a')?.getAttribute('href')).toBe('#/author/AT/drafts/DRAFT-0001');
    expect(find(element, 'wb-draft')).toBeUndefined();
  });

  it('says why a draft cannot be read, next to the others, and offers to delete it instead of opening it', async () => {
    const unreadable: DraftSummary = { id: 'DRAFT-0003', suite: '', generator: '', label: '', version: '', createdAt: '2026-12-23T10:00:00Z', testScripts: 0, fixtures: 0, problem: 'The draft DRAFT-0003 cannot be read: Unexpected end-of-input' };
    const listDrafts = vi.fn().mockResolvedValueOnce([unreadable, ...summaries]).mockResolvedValue(summaries);
    const deleteDraft = vi.fn().mockResolvedValue(undefined);
    const confirm = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValue(true);
    const element = mount<WbDrafts>('wb-drafts', { api: fakeApi({ listDrafts, deleteDraft }), suite: 'AT' });
    await flush(element);

    const row = find(element, 'tr.unreadable') as HTMLElement;
    expect(findAll(element, 'tbody tr')).toHaveLength(3);
    expect(textOf(row)).toContain('Unexpected end-of-input');
    expect(find(row, 'a')).toBeUndefined();

    (find(row, 'button.danger') as HTMLButtonElement).click();
    await flush(element);
    expect(deleteDraft).not.toHaveBeenCalled();

    (find(row, 'button.danger') as HTMLButtonElement).click();
    await flush(element);
    expect(deleteDraft).toHaveBeenCalledExactlyOnceWith('DRAFT-0003');
    expect(findAll(element, 'tbody tr')).toHaveLength(2);
    confirm.mockRestore();
  });

  it('asks again for the drafts of another suite', async () => {
    const listDrafts = vi.fn().mockResolvedValue([]);
    const element = mount<WbDrafts>('wb-drafts', { api: fakeApi({ listDrafts }), suite: 'AT' });
    await flush(element);

    element.suite = 'Other';
    await flush(element);

    expect(listDrafts).toHaveBeenLastCalledWith('Other');
  });

  it('opens the draft that the address names', async () => {
    const getDraft = vi.fn().mockResolvedValue(draft());
    const element = mount<WbDrafts>('wb-drafts', { api: fakeApi({ listDrafts: vi.fn().mockResolvedValue(summaries), getDraft }), suite: 'AT', selected: 'DRAFT-0001' });
    await flush(element);

    expect(getDraft).toHaveBeenCalledWith('DRAFT-0001', false);
    expect(textOf(find(element, 'wb-draft') as HTMLElement)).toContain('Draft DRAFT-0001: Read Patient');
  });

  it('can be saved from a suite below the workspace, and says so for one that is not', async () => {
    const api = fakeApi({ listDrafts: vi.fn().mockResolvedValue(summaries), getDraft: vi.fn().mockResolvedValue(draft()) });
    const writable = mount<WbDrafts>('wb-drafts', { api, suite: 'AT', selected: 'DRAFT-0001' });
    const readOnly = mount<WbDrafts>('wb-drafts', { api, suite: 'AT', selected: 'DRAFT-0001', writable: false });
    await flush(writable);
    await flush(readOnly);

    expect(find(writable, '.read-only')).toBeUndefined();
    expect((find(writable, 'button.save-to-suite') as HTMLButtonElement).disabled).toBe(false);
    expect(textOf(find(readOnly, '.read-only') as HTMLElement)).toContain('outside the workspace');
    expect((find(readOnly, 'button.save-to-suite') as HTMLButtonElement).disabled).toBe(true);
  });
});

describe('a draft of a suite that is outside the workspace', () => {
  afterEach(() => (document.body.innerHTML = ''));

  it('is read, validated and edited as before, but "Save to suite" is off, with the reason next to it', async () => {
    const getDraft = vi.fn().mockResolvedValue(draft());
    const updateDraftArtifact = vi.fn().mockResolvedValue(draft());
    const element = mount<WbDraft>('wb-draft', { api: fakeApi({ getDraft, updateDraftArtifact }), draftId: 'DRAFT-0001', suite: 'AT', writable: false });
    await flush(element);

    const save = find<HTMLButtonElement>(element, 'button.save-to-suite') as HTMLButtonElement;
    expect(save.disabled).toBe(true);
    expect(save.title).toContain('outside the workspace');
    expect(textOf(find(element, '.why-off') as HTMLElement)).toContain('outside the workspace');
    save.click();
    await flush(element);
    expect(find(element, 'wb-draft-save')).toBeUndefined();

    // reading, validating and editing the draft (it is kept in the workspace) stay possible
    expect((find(element, 'button.validate') as HTMLButtonElement).disabled).toBe(false);
    (find(element, 'button.validate') as HTMLButtonElement).click();
    await flush(element);
    expect(getDraft).toHaveBeenLastCalledWith('DRAFT-0001', true);
    typeInto(find<HTMLInputElement>(element, 'input.name') as HTMLInputElement, 'TestScript-renamed.json');
    find<HTMLInputElement>(element, 'input.name')?.dispatchEvent(new Event('change'));
    await flush(element);
    expect(updateDraftArtifact).toHaveBeenCalledExactlyOnceWith('DRAFT-0001', 'a1', { name: 'TestScript-renamed.json' });
  });

  it('cannot be confirmed in the list of files, whatever is ticked, and nothing is sent', async () => {
    const saveDraft = vi.fn();
    const element = mount<WbDraftSave>('wb-draft-save', {
      api: fakeApi({ saveDraft }),
      draft: draft({ artifacts: [artifact('a1', 'testscript', 'TestScript-read.json'), artifact('a2', 'fixture', 'Patient-p1.json', { exists: true })] }),
      writable: false,
    });
    await flush(element);

    const box = find<HTMLInputElement>(element, 'input.replace') as HTMLInputElement;
    expect(box.disabled).toBe(true);
    const confirm = find<HTMLButtonElement>(element, 'button.confirm') as HTMLButtonElement;
    expect(confirm.disabled).toBe(true);
    expect(textOf(find(element, '.why-off') as HTMLElement)).toContain('outside the workspace');
    confirm.click();
    await flush(element);

    expect(saveDraft).not.toHaveBeenCalled();
  });
});
