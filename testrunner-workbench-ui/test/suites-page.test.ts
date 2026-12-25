import { afterEach, describe, expect, it, vi } from 'vitest';
import type { ServerProfile, SuiteView, TestScriptEntry } from '../src/api/types';
import type { WbSuites } from '../src/ui/suites';
import { choose, fakeApi, find, findAll, flush, mount, textOf, typeInto } from './helpers';

await import('../src/ui/suites');

const servers: ServerProfile[] = [
  { id: 'first', name: 'First HAPI', baseUrl: 'http://localhost:8080/fhir', headers: {} },
  { id: 'second', name: 'Second HAPI', baseUrl: 'http://localhost:8082/fhir', headers: {} },
];
const suite = (change: Partial<SuiteView> = {}): SuiteView => ({ name: 'multi', path: 'suites/multi', exists: true, writable: true, fhirVersion: 'R4', igs: [], server: 'first', fhirServers: {}, ...change });
const entry = (file: string, destinations: number[]): TestScriptEntry => ({ file, state: 'ok', tests: 1, destinations, problems: 0, warnings: 0, size: 10, modified: '2026-12-24T10:00:00Z' });

async function open(suites: SuiteView[], entries: TestScriptEntry[] = [entry('TestScript-both.json', [1, 2]), entry('TestScript-one.json', [])]) {
  const methods = {
    listSuites: vi.fn().mockResolvedValue(suites),
    listIgs: vi.fn().mockResolvedValue([]),
    listServers: vi.fn().mockResolvedValue(servers),
    listTestScripts: vi.fn().mockResolvedValue(entries),
    createSuite: vi.fn().mockResolvedValue(suite()),
    updateSuite: vi.fn().mockResolvedValue(suite()),
  };
  const page = mount<WbSuites>('wb-suites', { api: fakeApi(methods) });
  await flush(page);
  return { page, methods };
}

const click = (page: HTMLElement, selector: string): void => (find(page, selector) as HTMLElement).click();

afterEach(() => {
  document.body.innerHTML = '';
});

describe('wb-suites: the servers of the destinations (ADR-0019)', () => {
  it('shows the mapping of a suite next to its server', async () => {
    const { page } = await open([suite({ fhirServers: { '2': 'second', '1': 'first' } })]);

    expect(textOf(find(page, 'td .destinations') as HTMLElement)).toBe('1 → first, 2 → second');
  });

  it('offers the destinations the TestScripts of the suite name, each with its files, and warns about the ones that are not mapped', async () => {
    const { page, methods } = await open([suite()]);

    click(page, 'tbody tr td .row button:nth-of-type(2)');
    await flush(page);

    expect(methods.listTestScripts).toHaveBeenCalledWith('multi');
    const rows = findAll(page, 'table.destinations-table tbody tr');
    expect(rows.map((r) => r.getAttribute('data-index'))).toEqual(['1', '2']);
    expect(textOf(rows[0] as HTMLElement)).toContain('TestScript-both.json');
    expect(textOf(find(page, '.unmapped') as HTMLElement)).toContain('Not mapped, though a TestScript for several servers names them: 1, 2');
  });

  it('saves the mapping the person chose, and only the indexes that have a server', async () => {
    const { page, methods } = await open([suite()]);
    click(page, 'tbody tr td .row button:nth-of-type(2)');
    await flush(page);

    const selects = findAll<HTMLSelectElement>(page, 'select.destination-server');
    choose(selects[0] as HTMLSelectElement, 'first');
    await flush(page);
    choose(findAll<HTMLSelectElement>(page, 'select.destination-server')[1] as HTMLSelectElement, 'second');
    await flush(page);
    expect(find(page, '.unmapped')).toBeUndefined();
    (findAll<HTMLButtonElement>(page, 'form button').find((b) => b.textContent === 'Save') as HTMLElement).click();
    await flush(page);

    expect(methods.updateSuite).toHaveBeenCalledTimes(1);
    expect(methods.updateSuite.mock.calls[0]).toEqual(['multi', expect.objectContaining({ fhirServers: { '1': 'first', '2': 'second' }, server: 'first' })]);
  });

  it('adds a destination by hand, within the limit of the server, and does not add one twice', async () => {
    const { page } = await open([suite()], []);
    click(page, 'tbody tr td .row button:nth-of-type(2)');
    await flush(page);
    expect(find(page, 'table.destinations-table')).toBeUndefined();

    const add = (value: string): void => {
      typeInto(find<HTMLInputElement>(page, 'input.new-destination') as HTMLInputElement, value);
      click(page, 'button.add-destination');
    };
    add('3');
    await flush(page);
    add('3');
    await flush(page);
    add('21');
    await flush(page);

    expect(findAll(page, 'table.destinations-table tbody tr').map((r) => r.getAttribute('data-index'))).toEqual(['3']);
  });

  it('does not read TestScripts for a suite whose folder does not exist, and a suite that cannot be read can still be edited', async () => {
    const { page, methods } = await open([suite({ exists: false })]);
    click(page, 'tbody tr td .row button:nth-of-type(2)');
    await flush(page);
    expect(methods.listTestScripts).not.toHaveBeenCalled();
    expect(textOf(find(page, '.destinations-form') as HTMLElement)).toContain('No TestScript of this suite names a destination');

    const broken = await open([suite()]);
    broken.methods.listTestScripts.mockRejectedValue(new Error('unreadable'));
    click(broken.page, 'tbody tr td .row button:nth-of-type(2)');
    await flush(broken.page);
    expect(find(broken.page, 'form')).toBeDefined();
  });

  it('keeps what a new suite names: no TestScript to read yet', async () => {
    const { page } = await open([]);

    click(page, 'button.primary');
    await flush(page);

    expect(textOf(find(page, '.destinations-form') as HTMLElement)).toContain('Save the suite and add TestScripts first');
  });
});
