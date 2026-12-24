import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from '../src/api/client';
import type { RunSummary, ServerProfile, SuiteView } from '../src/api/types';
import { formatSpan, formatStarted } from '../src/lib/runs';
import type { WbRuns } from '../src/ui/runs';
import { fakeApi, find, findAll, flush, mount, textOf, tick } from './helpers';
import { FakeEventSource, HOSTILE, counts, preview, runEvent, runSummary, runView, testScript } from './run-samples';

await import('../src/ui/runs');

const suites: SuiteView[] = [
  { name: 'AT', path: 'suites/at', exists: true, writable: true, fhirVersion: 'R4', igs: [], server: 'local', fhirServers: {} },
  { name: 'Other', path: 'suites/other', exists: true, writable: true, fhirVersion: 'R5', igs: [], fhirServers: {} },
];
const servers: ServerProfile[] = [{ id: 'local', name: 'Local HAPI', baseUrl: 'http://localhost:8080/fhir', headers: {} }];

const history: RunSummary[] = [
  runSummary('run_20261223_100000', 'finished', { outcome: 'pass', counts: counts({ total: 5, finished: 5, pass: 5 }), durationMs: 65_000, suites: ['AT'] }),
  runSummary('check_20261223_090000', 'finished', { mode: 'check', outcome: 'fail', counts: counts({ total: 3, finished: 3, pass: 1, fail: 2 }), durationMs: 800 }),
  runSummary('run_20261222_080000', 'incomplete', { startedAt: '2026-12-22T08:00:00Z' }),
  runSummary('run_20261221_080000', 'failed'),
  runSummary('run_20261220_080000', 'stopped', { outcome: 'skip' }),
];

async function open(extra: Record<string, unknown> = {}) {
  const methods = {
    listSuites: vi.fn().mockResolvedValue(suites),
    listServers: vi.fn().mockResolvedValue(servers),
    listRuns: vi.fn().mockResolvedValue(history),
    getRun: vi.fn().mockImplementation((id: string) => Promise.resolve(runView('finished', { id, outcome: 'pass' }))),
    startRun: vi.fn().mockResolvedValue(runView('running', { id: 'run_new', counts: counts({ total: 2 }), testScripts: [testScript(0), testScript(1)] })),
    previewRun: vi.fn().mockResolvedValue(preview()),
    cancelRun: vi.fn(),
    ...extra,
  };
  const page = mount<WbRuns>('wb-runs', { api: fakeApi(methods), eventSource: FakeEventSource.factory, pollMillis: 500 });
  await flush(page);
  return { page, methods: methods as Record<string, ReturnType<typeof vi.fn>> };
}

const rows = (page: WbRuns) => findAll(page, 'table.history tr.run');
const start = (page: WbRuns) => find<HTMLElement>(page, 'wb-run-start') as HTMLElement;
const detail = (page: WbRuns) => find<HTMLElement & { runId: string }>(page, 'wb-run-detail');

beforeEach(() => {
  FakeEventSource.all = [];
  window.location.hash = '#/runs';
});
afterEach(() => {
  document.body.innerHTML = '';
  window.location.hash = '';
});

describe('wb-runs: what the page shows', () => {
  it('loads the suites, the servers and the history, and gives the form the suites and the servers', async () => {
    const { page, methods } = await open();

    expect(methods['listSuites']).toHaveBeenCalledTimes(1);
    expect(methods['listServers']).toHaveBeenCalledTimes(1);
    expect(methods['listRuns']).toHaveBeenCalledTimes(1);
    expect(findAll(page, 'input.run-suite').map((b) => (b as HTMLInputElement).value)).toEqual(['AT', 'Other']);
    expect([...(find(page, 'select.run-server') as HTMLSelectElement).options].map((o) => o.value)).toEqual(['', 'local']);
  });

  it('explains that one run runs at a time and that a run is a folder the command line can repeat', async () => {
    const { page } = await open();

    const note = textOf(find(page, 'section > p.muted') as HTMLElement);
    expect(note).toContain('One run runs at a time');
    expect(note).toContain('a folder in runs/');
    expect(note).toContain('--config=effective-config.yml');
  });

  it('shows no run when none is open', async () => {
    const { page } = await open();

    expect(detail(page)).toBeUndefined();
  });

  it('shows why the page cannot be loaded', async () => {
    const problem = { type: 'urn:testrunner:problem:workspace-invalid', title: 'x', status: 500, detail: 'The workspace is broken' };
    const { page } = await open({ listRuns: vi.fn().mockRejectedValue(new ApiError(500, problem)) });

    expect(textOf(find(page, 'wb-problem') as HTMLElement)).toContain('The workspace is broken');
  });
});

describe('wb-runs: the history', () => {
  it('has a table with a row for each run, by its id', async () => {
    const { page } = await open();

    expect(find(page, 'table.history')).toBeDefined();
    expect(rows(page).map((r) => r.getAttribute('data-id'))).toEqual(history.map((r) => r.id));
  });

  it('shows the id as a link to #/runs/<id>, the mode, the state, the outcome, pass/total, the start and the duration', async () => {
    const { page } = await open();

    const first = rows(page)[0] as HTMLElement;
    const link = first.querySelector('a.run-link') as HTMLAnchorElement;
    expect([link.textContent, link.getAttribute('href')]).toEqual(['run_20261223_100000', '#/runs/run_20261223_100000']);
    const cells = [...first.querySelectorAll('td')].map((td) => td.textContent?.trim());
    expect(cells).toEqual(['run_20261223_100000', 'run', 'finished', 'pass', '5/5', formatStarted('2026-12-23T10:00:00Z'), '1 min 05 s']);
    expect(first.querySelector('.state-cell .pill')?.classList.contains('ok')).toBe(true);
    expect(first.querySelector('.outcome-cell .pill')?.classList.contains('ok')).toBe(true);

    const check = rows(page)[1] as HTMLElement;
    expect([...check.querySelectorAll('td')].map((td) => td.textContent?.trim()).slice(1, 6)).toEqual(['check', 'finished', 'fail', '1/3', formatStarted('2026-12-23T10:00:00Z')]);
    expect(check.querySelector('.state-cell .pill')?.classList.contains('bad')).toBe(true);
    expect(check.querySelector('.took')?.textContent).toBe(formatSpan(800));
  });

  it('shows the state of a run without a result, a failed one and a cancelled one, and no outcome where there is none', async () => {
    const { page } = await open();

    const states = rows(page).map((r) => r.querySelector('.state-cell')?.textContent?.trim());
    expect(states).toEqual(['finished', 'finished', 'incomplete', 'failed', 'stopped']);
    expect(rows(page)[2]?.querySelector('.outcome-cell')?.textContent?.trim()).toBe('');
    expect(rows(page)[2]?.querySelector('.state-cell .pill')?.classList.contains('warn')).toBe(true);
    expect(rows(page)[3]?.querySelector('.state-cell .pill')?.classList.contains('bad')).toBe(true);
    expect(rows(page)[4]?.querySelector('.outcome-cell')?.textContent?.trim()).toBe('skip');
  });

  it('says that there is no run yet instead of showing an empty table', async () => {
    const { page } = await open({ listRuns: vi.fn().mockResolvedValue([]) });

    expect(find(page, 'table.history')).toBeUndefined();
    expect(textOf(find(page, '.no-runs') as HTMLElement)).toContain('No run yet');
  });

  it('shows a run that has not a time as it is, and one without a duration with an empty cell', async () => {
    const { page } = await open({ listRuns: vi.fn().mockResolvedValue([runSummary('run_x', 'incomplete', { startedAt: 'unknown' })]) });

    expect(rows(page)[0]?.querySelector('.started')?.textContent).toBe('unknown');
    expect(rows(page)[0]?.querySelector('.took')?.textContent).toBe('');
  });

  it('shows what the folders say as text', async () => {
    const { page } = await open({ listRuns: vi.fn().mockResolvedValue([runSummary(HOSTILE, 'finished', { mode: HOSTILE as 'run', startedAt: HOSTILE })]) });

    expect(findAll(page, 'img, script')).toHaveLength(0);
    expect(find(page, 'a.run-link')?.textContent).toBe(HOSTILE);
    expect(find(page, 'a.run-link')?.getAttribute('href')).toBe(`#/runs/${encodeURIComponent(HOSTILE)}`);
  });

  it('highlights the row of the run that is open, and only that one', async () => {
    window.location.hash = '#/runs/check_20261223_090000';
    const { page } = await open();

    expect(rows(page).map((r) => r.classList.contains('open'))).toEqual([false, true, false, false, false]);
  });

  it('highlights no row where the run that is open is not in the history', async () => {
    window.location.hash = '#/runs/run_unlisted';
    const { page } = await open();

    expect(rows(page).some((r) => r.classList.contains('open'))).toBe(false);
  });
});

describe('wb-runs: the address', () => {
  it('opens the detail of the run that #/runs/<id> names', async () => {
    window.location.hash = '#/runs/run_20261223_100000';
    const { page, methods } = await open();

    expect(detail(page)?.runId).toBe('run_20261223_100000');
    expect(methods['getRun']).toHaveBeenCalledExactlyOnceWith('run_20261223_100000');
    expect(textOf(find(page, '.run-id') as HTMLElement)).toBe('run_20261223_100000');
  });

  it('decodes the id of the address', async () => {
    window.location.hash = `#/runs/${encodeURIComponent('run a/b')}`;
    const { page, methods } = await open();

    expect(detail(page)?.runId).toBe('run a/b');
    expect(methods['getRun']).toHaveBeenCalledWith('run a/b');
  });

  it('opens a run when a link of the history is followed, and closes it at #/runs', async () => {
    const { page, methods } = await open();
    expect(detail(page)).toBeUndefined();

    window.location.hash = '#/runs/run_20261222_080000';
    window.dispatchEvent(new HashChangeEvent('hashchange'));
    await flush(page);
    expect(detail(page)?.runId).toBe('run_20261222_080000');
    expect(methods['getRun']).toHaveBeenCalledWith('run_20261222_080000');
    expect(rows(page).map((r) => r.classList.contains('open'))).toEqual([false, false, true, false, false]);

    window.location.hash = '#/runs';
    window.dispatchEvent(new HashChangeEvent('hashchange'));
    await flush(page);
    expect(detail(page)).toBeUndefined();
    expect(rows(page).some((r) => r.classList.contains('open'))).toBe(false);
  });

  it('shows the other run when the address changes from one run to another', async () => {
    window.location.hash = '#/runs/run_20261223_100000';
    const { page, methods } = await open();

    window.location.hash = '#/runs/check_20261223_090000';
    window.dispatchEvent(new HashChangeEvent('hashchange'));
    await flush(page);

    expect(methods['getRun']).toHaveBeenLastCalledWith('check_20261223_090000');
    expect(textOf(find(page, '.run-id') as HTMLElement)).toBe('check_20261223_090000');
  });

  it('stops listening to the address when it is removed', async () => {
    const { page } = await open();

    page.remove();
    window.location.hash = '#/runs/run_20261223_100000';
    window.dispatchEvent(new HashChangeEvent('hashchange'));

    expect(page.openId).toBeUndefined();
  });
});

describe('wb-runs: starting a run', () => {
  const startFromForm = async (page: WbRuns) => {
    tick(findAll<HTMLInputElement>(page, 'input.run-suite')[0] as HTMLInputElement);
    await flush(page);
    (find(page, 'button.start') as HTMLButtonElement).click();
    await flush(page);
  };

  it('posts the form, changes the address to #/runs/<id> and shows the run that was started', async () => {
    const { page, methods } = await open();

    await startFromForm(page);

    expect(methods['startRun']).toHaveBeenCalledExactlyOnceWith({ suites: ['AT'], mode: 'run', testScripts: [], tests: [], options: {}, secrets: {} });
    expect(window.location.hash).toBe('#/runs/run_new');
    expect(detail(page)?.runId).toBe('run_new');
    expect(methods['getRun']).toHaveBeenCalledWith('run_new');
    expect(textOf(find(page, '.run-id') as HTMLElement)).toBe('run_new');
  });

  it('reloads the history for the run that has started', async () => {
    const started = runSummary('run_new', 'running');
    const { page, methods } = await open({
      listRuns: vi.fn().mockResolvedValueOnce(history).mockResolvedValue([started, ...history]),
      getRun: vi.fn().mockResolvedValue(runView('running', { id: 'run_new', counts: counts({ total: 2 }) })),
    });

    await startFromForm(page);

    expect(methods['listRuns']).toHaveBeenCalledTimes(2);
    expect(rows(page)[0]?.getAttribute('data-id')).toBe('run_new');
    expect(rows(page)[0]?.classList.contains('open')).toBe(true);
  });

  it('reloads the history once more when the run has ended by the time it is read', async () => {
    const { page, methods } = await open();

    await startFromForm(page);

    expect(methods['listRuns']).toHaveBeenCalledTimes(3);
    expect((find(page, 'button.start') as HTMLButtonElement).disabled).toBe(false);
  });

  it('turns Start off while the run is on its way, says which run, and turns it on when it has ended and reloads the history', async () => {
    const running = runView('running', { id: 'run_new', counts: counts({ total: 2 }), testScripts: [testScript(0), testScript(1)] });
    const finished = runView('finished', { id: 'run_new', outcome: 'pass', counts: counts({ total: 2, finished: 2, pass: 2 }) });
    const { page, methods } = await open({
      startRun: vi.fn().mockResolvedValue(running),
      getRun: vi.fn().mockResolvedValueOnce(running).mockResolvedValue(finished),
    });
    await startFromForm(page);

    expect((find(page, 'button.start') as HTMLButtonElement).disabled).toBe(true);
    expect(textOf(find(page, '.start-why') as HTMLElement)).toContain('Run run_new is running');
    expect(FakeEventSource.last.url).toBe('/api/v1/runs/run_new/events');
    expect(methods['listRuns']).toHaveBeenCalledTimes(2);

    FakeEventSource.last.emit(runEvent(1, 'run-finished', 'Done', { run: 'run_new', outcome: 'pass', counts: finished.counts }));
    await flush(page);

    expect((find(page, 'button.start') as HTMLButtonElement).disabled).toBe(false);
    expect(find(page, '.start-why')).toBeUndefined();
    expect(methods['listRuns']).toHaveBeenCalledTimes(3);
    expect(textOf(find(page, '.run-state') as HTMLElement)).toBe('finished');
  });

  it('reloads the history when a run that was cancelled has stopped', async () => {
    const running = runView('running', { id: 'run_new', counts: counts({ total: 2 }) });
    const { page, methods } = await open({
      startRun: vi.fn().mockResolvedValue(running),
      getRun: vi.fn().mockResolvedValueOnce(running).mockResolvedValue(runView('stopped', { id: 'run_new' })),
      cancelRun: vi.fn().mockResolvedValue({ ...running, state: 'stopping' }),
    });
    await startFromForm(page);

    (find(page, 'button.cancel') as HTMLButtonElement).click();
    await flush(page);
    expect((find(page, 'button.start') as HTMLButtonElement).disabled).toBe(true);
    FakeEventSource.last.emit(runEvent(1, 'run-stopped', 'Stopped', { run: 'run_new' }));
    await flush(page);

    expect(methods['cancelRun']).toHaveBeenCalledWith('run_new');
    expect((find(page, 'button.start') as HTMLButtonElement).disabled).toBe(false);
    expect(methods['listRuns']).toHaveBeenCalledTimes(3);
  });

  it('shows run-active (409) from the form and leaves the address and the detail as they are', async () => {
    const problem = { type: 'urn:testrunner:problem:run-active', title: 'x', status: 409, detail: 'run_old is running' };
    const { page } = await open({ startRun: vi.fn().mockRejectedValue(new ApiError(409, problem)) });

    await startFromForm(page);

    expect(textOf(start(page))).toContain('Another run is running');
    expect(window.location.hash).toBe('#/runs');
    expect(detail(page)).toBeUndefined();
  });

  it('opens the finished runs of the history without turning Start off', async () => {
    window.location.hash = '#/runs/run_20261223_100000';
    const { page } = await open();

    expect((find(page, 'button.start') as HTMLButtonElement).disabled).toBe(false);
  });

  it('turns Start off for a run of the address that is running, until the address names another run', async () => {
    window.location.hash = '#/runs/run_busy';
    const busy = runView('running', { id: 'run_busy', counts: counts({ total: 1 }) });
    const { page } = await open({ getRun: vi.fn().mockResolvedValue(busy) });
    expect((find(page, 'button.start') as HTMLButtonElement).disabled).toBe(true);

    window.location.hash = '#/runs/run_20261223_100000';
    window.dispatchEvent(new HashChangeEvent('hashchange'));
    await flush(page);

    expect((find(page, 'button.start') as HTMLButtonElement).disabled).toBe(false);
  });
});
