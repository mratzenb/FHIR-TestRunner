import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from '../src/api/client';
import type { PhaseMessageView, RawExchange, RunView } from '../src/api/types';
import type { LiveRun } from '../src/lib/runs';
import type { WbRunDetail } from '../src/ui/run-detail';
import { fakeApi, find, findAll, flush, mount, textOf } from './helpers';
import { FakeEventSource, HOSTILE, RUN, action, counts, phase, runEvent, runView, testScript } from './run-samples';

await import('../src/ui/run-detail');

const STOPPING = 'Stopping: the running request finishes first, then the teardown runs';

const exchange = (change: Partial<RawExchange> = {}): RawExchange => ({ id: 'REQ-0001', request: 'GET /Patient/1 HTTP/1.1\nAccept: application/fhir+json', response: 'HTTP/1.1 200 OK\n\n{"resourceType":"Patient"}', error: '', ...change });

const runningView = () =>
  runView('running', {
    counts: counts({ total: 5, running: 1, finished: 2, pass: 2 }),
    testScripts: [testScript(0, 'finished', { outcome: 'pass' }), testScript(1, 'finished', { outcome: 'pass' }), testScript(2, 'running'), testScript(3), testScript(4)],
  });

async function open(view: RunView, extra: Record<string, unknown> = {}, props: Partial<WbRunDetail> = {}) {
  const methods = { getRun: vi.fn().mockResolvedValue(view), ...extra };
  const element = mount<WbRunDetail>('wb-run-detail', { api: fakeApi(methods), runId: view.id, eventSource: FakeEventSource.factory, pollMillis: 500, ...props });
  await flush(element);
  return { element, methods: methods as Record<string, ReturnType<typeof vi.fn>> };
}

const text = (element: WbRunDetail, selector: string) => textOf(find(element, selector) as HTMLElement);
const click = (element: WbRunDetail, selector: string) => (find(element, selector) as HTMLButtonElement).click();
const injected = (element: WbRunDetail) => findAll(element, 'img, script');

beforeEach(() => {
  FakeEventSource.all = [];
});
afterEach(() => {
  window.location.hash = '';
  vi.useRealTimers();
  document.body.innerHTML = '';
});

describe('wb-run-detail: a run that is running', () => {
  it('shows the id, the state, the counts and the progress', async () => {
    const { element } = await open(runningView());

    expect(text(element, '.run-id')).toBe(RUN);
    expect(text(element, '.run-state')).toBe('running');
    expect(find(element, '.run-outcome')).toBeUndefined();
    expect(find(element, '.counts')?.textContent).toBe('2 of 5 TestScripts ended: 2 pass, 0 fail, 0 error, 0 skip');
    expect(find<HTMLProgressElement>(element, 'progress.run-progress')?.value).toBe(0.4);
    expect(find(element, 'button.cancel')).toBeDefined();
  });

  it('shows a row for each TestScript with its state and, once it has one, its outcome', async () => {
    const { element } = await open(runningView());

    const rows = findAll(element, '.testscript');
    expect(rows.map((r) => r.getAttribute('data-index'))).toEqual(['0', '1', '2', '3', '4']);
    expect(rows.map((r) => textOf(r.querySelector('.state') as HTMLElement))).toEqual(['finished', 'finished', 'running', 'waiting', 'waiting']);
    expect(rows.map((r) => r.querySelector('.outcome')?.textContent ?? null)).toEqual(['pass', 'pass', null, null, null]);
    expect(textOf(rows[2] as HTMLElement)).toContain('Script 2');
    expect(textOf(rows[2] as HTMLElement)).toContain('TestScript-2.json');
    expect(textOf(rows[2] as HTMLElement)).toContain('http://localhost:8080/fhir');
  });

  it('follows the events of the run, and not those of another', async () => {
    await open(runningView());

    expect(FakeEventSource.all).toHaveLength(1);
    expect(FakeEventSource.last.url).toBe(`/api/v1/runs/${RUN}/events`);
  });

  it('updates the counts, the progress and the feed as the events come, the newest feed line last', async () => {
    const { element } = await open(runningView());
    const source = FakeEventSource.last;

    source.emit(runEvent(1, 'action-finished', 'GET Patient/1: 200', { counts: counts({ total: 5, running: 1, finished: 2, pass: 2 }), outcome: 'pass' }));
    source.emit(runEvent(2, 'action-finished', 'The status is 200', { counts: counts({ total: 5, running: 1, finished: 2, pass: 2 }), outcome: 'pass' }));
    source.emit(runEvent(3, 'testscript-finished', 'Script 2 passed', { counts: counts({ total: 5, running: 0, finished: 3, pass: 3 }), outcome: 'pass' }));
    await flush(element);

    expect(find(element, '.counts')?.textContent).toBe('3 of 5 TestScripts ended: 3 pass, 0 fail, 0 error, 0 skip');
    expect(find<HTMLProgressElement>(element, 'progress.run-progress')?.value).toBe(0.6);
    expect(findAll(element, 'ul.feed li').map((li) => li.textContent)).toEqual(['GET Patient/1: 200', 'The status is 200', 'Script 2 passed']);
    expect(text(element, '.run-state')).toBe('running');
  });

  it('reads the TestScripts again when one finishes, so that its row and phases are there', async () => {
    const after = runView('running', {
      counts: counts({ total: 5, running: 0, finished: 3, pass: 3 }),
      testScripts: [testScript(0, 'finished', { outcome: 'pass' }), testScript(1, 'finished', { outcome: 'pass' }), testScript(2, 'finished', { outcome: 'pass', phases: [phase()] }), testScript(3), testScript(4)],
    });
    const { element, methods } = await open(runningView(), { getRun: vi.fn().mockResolvedValueOnce(runningView()).mockResolvedValue(after) });

    FakeEventSource.last.emit(runEvent(1, 'testscript-finished', 'Script 2 passed', { counts: after.counts }));
    await flush(element);

    expect(methods['getRun']).toHaveBeenCalledTimes(2);
    expect(textOf(findAll(element, '.testscript')[2]?.querySelector('.state') as HTMLElement)).toBe('finished');
    expect(findAll(element, '.testscript')[2]?.querySelector('details.phases')).not.toBeNull();
  });

  it('ends with the result when the run-finished event comes: closes the stream, reads the run, shows state and outcome', async () => {
    const finished = runView('finished', {
      outcome: 'fail',
      durationMs: 65_000,
      counts: counts({ total: 5, finished: 5, pass: 4, fail: 1 }),
      testScripts: [testScript(0, 'finished', { outcome: 'pass' }), testScript(1, 'finished', { outcome: 'fail' })],
    });
    const { element } = await open(runningView(), { getRun: vi.fn().mockResolvedValueOnce(runningView()).mockResolvedValue(finished) });
    const source = FakeEventSource.last;
    const changes: LiveRun[] = [];
    element.addEventListener('run-change', (e) => changes.push((e as CustomEvent<LiveRun>).detail));

    source.emit(runEvent(9, 'run-finished', 'Run finished', { counts: finished.counts, outcome: 'fail' }));
    await flush(element);

    expect(source.closed).toBe(true);
    expect(text(element, '.run-state')).toBe('finished');
    expect(text(element, '.run-outcome')).toBe('fail');
    expect(find(element, '.run-outcome')?.classList.contains('bad')).toBe(true);
    expect(find(element, '.counts')?.textContent).toBe('5 of 5 TestScripts ended: 4 pass, 1 fail, 0 error, 0 skip');
    expect(find(element, 'progress.run-progress')).toBeUndefined();
    expect(find(element, 'button.cancel')).toBeUndefined();
    expect(text(element, '.run-meta')).toContain('took 1 min 05 s');
    expect(changes.at(-1)).toMatchObject({ state: 'finished', outcome: 'fail' });
  });

  it('tells the page about every change, with the id of the run', async () => {
    const changes: LiveRun[] = [];
    const element = mount<WbRunDetail>('wb-run-detail', { api: fakeApi({ getRun: vi.fn().mockResolvedValue(runningView()) }), runId: RUN, eventSource: FakeEventSource.factory });
    element.addEventListener('run-change', (e) => changes.push((e as CustomEvent<LiveRun>).detail));
    await flush(element);

    FakeEventSource.last.emit(runEvent(1, 'action-finished', 'x'));

    expect(changes.map((c) => [c.id, c.state])).toEqual([[RUN, 'running'], [RUN, 'running']]);
  });

  it('shows how a run ended that was stopped, and one that failed', async () => {
    const stopped = await open(runningView(), { getRun: vi.fn().mockResolvedValueOnce(runningView()).mockResolvedValue(runView('stopped')) });
    FakeEventSource.last.emit(runEvent(1, 'run-stopped', 'Cancelled'));
    await flush(stopped.element);
    expect(text(stopped.element, '.run-state')).toBe('stopped');
    expect(textOf(stopped.element)).toContain('cancelled in the workbench');
    document.body.innerHTML = '';

    const failed = await open(runningView(), { getRun: vi.fn().mockResolvedValueOnce(runningView()).mockResolvedValue(runView('failed', { error: 'The runner ran out of memory' })) });
    FakeEventSource.last.emit(runEvent(1, 'run-failed', 'The runner ran out of memory'));
    await flush(failed.element);
    expect(text(failed.element, '.run-state')).toBe('failed');
    expect(text(failed.element, '.run-error')).toContain('The runner ran out of memory');
  });

  it('shows the lines of the feed as text', async () => {
    const { element } = await open(runningView());

    FakeEventSource.last.emit(runEvent(1, 'action-finished', HOSTILE));
    await flush(element);

    expect(injected(element)).toHaveLength(0);
    expect(findAll(element, 'ul.feed li')[0]?.textContent).toBe(HOSTILE);
  });

  it('marks the feed lines of a warning and of a failure', async () => {
    const { element } = await open(runningView());

    FakeEventSource.last.emit(runEvent(1, 'action-finished', 'holds, but', { warning: true, outcome: 'pass' }));
    FakeEventSource.last.emit(runEvent(2, 'action-finished', 'does not hold', { outcome: 'fail' }));
    FakeEventSource.last.emit(runEvent(3, 'action-finished', 'fine', { outcome: 'pass' }));
    await flush(element);

    expect(findAll(element, 'ul.feed li').map((li) => li.className)).toEqual(['warn', 'bad', '']);
  });

  it('follows by polling where there is no EventSource, and says that the feed needs the stream', async () => {
    vi.useFakeTimers();
    const finished = runView('finished', { outcome: 'pass', counts: counts({ total: 5, finished: 5, pass: 5 }) });
    const { element, methods } = await open(runningView(), { getRun: vi.fn().mockResolvedValueOnce(runningView()).mockResolvedValueOnce(runningView()).mockResolvedValue(finished) }, { eventSource: undefined });
    expect(textOf(element)).toContain('Following by polling');
    expect(methods['getRun']).toHaveBeenCalledTimes(2);

    await vi.advanceTimersByTimeAsync(500);
    await flush(element);

    expect(methods['getRun']).toHaveBeenCalledTimes(3);
    expect(text(element, '.run-state')).toBe('finished');
    expect(text(element, '.run-outcome')).toBe('pass');
    await vi.advanceTimersByTimeAsync(5000);
    expect(methods['getRun']).toHaveBeenCalledTimes(3);
  });

  it('stops following when it is removed from the page', async () => {
    const { element } = await open(runningView());

    element.remove();

    expect(FakeEventSource.last.closed).toBe(true);
  });

  it('opens the stream of the other run when it is given another run', async () => {
    const other = runView('running', { id: 'run_other' });
    const { element, methods } = await open(runningView(), { getRun: vi.fn().mockImplementation((id: string) => Promise.resolve(id === RUN ? runningView() : other)) });
    const first = FakeEventSource.last;

    element.runId = 'run_other';
    await flush(element);

    expect(first.closed).toBe(true);
    expect(methods['getRun']).toHaveBeenLastCalledWith('run_other');
    expect(FakeEventSource.last.url).toBe('/api/v1/runs/run_other/events');
    expect(text(element, '.run-id')).toBe('run_other');
  });
});

describe('wb-run-detail: cancel', () => {
  it('calls cancelRun, and shows that it is stopping: no Cancel, the text, the state pill', async () => {
    const cancelRun = vi.fn().mockResolvedValue({ ...runningView(), state: 'stopping' });
    const { element } = await open(runningView(), { cancelRun });
    expect(textOf(element)).not.toContain(STOPPING);

    click(element, 'button.cancel');
    await flush(element);

    expect(cancelRun).toHaveBeenCalledExactlyOnceWith(RUN);
    expect(text(element, '.run-state')).toBe('stopping');
    expect(find(element, '.run-state')?.classList.contains('warn')).toBe(true);
    expect(text(element, '.stopping')).toContain(STOPPING);
    expect(find(element, 'button.cancel')).toBeUndefined();
  });

  it('stays stopping while the events go on, until the run is stopped', async () => {
    const cancelRun = vi.fn().mockResolvedValue({ ...runningView(), state: 'stopping' });
    const { element } = await open(runningView(), { cancelRun, getRun: vi.fn().mockResolvedValueOnce(runningView()).mockResolvedValue(runView('stopped')) });
    click(element, 'button.cancel');
    await flush(element);

    FakeEventSource.last.emit(runEvent(1, 'action-finished', 'the running request finishes', { counts: counts({ total: 5, running: 1, finished: 2, pass: 2 }) }));
    await flush(element);
    expect(text(element, '.run-state')).toBe('stopping');
    expect(textOf(element)).toContain(STOPPING);

    FakeEventSource.last.emit(runEvent(2, 'run-stopped', 'Stopped'));
    await flush(element);
    expect(text(element, '.run-state')).toBe('stopped');
    expect(find(element, '.stopping')).toBeUndefined();
  });

  it('shows a run that was already stopping when it was opened, and follows it, without a Cancel', async () => {
    const { element } = await open(runView('stopping', { counts: counts({ total: 3, running: 1 }) }));

    expect(text(element, '.run-state')).toBe('stopping');
    expect(textOf(element)).toContain(STOPPING);
    expect(find(element, 'button.cancel')).toBeUndefined();
    expect(FakeEventSource.all).toHaveLength(1);
    expect(find(element, 'progress.run-progress')).toBeDefined();
  });

  it('offers Cancel to a run that is running only', async () => {
    for (const state of ['finished', 'stopped', 'failed', 'incomplete'] as const) {
      const { element } = await open(runView(state));
      expect(find(element, 'button.cancel')).toBeUndefined();
      document.body.innerHTML = '';
    }
  });

  it('shows why a cancel failed, and leaves the run as it is', async () => {
    const problem = { type: 'urn:testrunner:problem:not-found', title: 'Not found', status: 404, detail: 'There is no run run_x' };
    const { element } = await open(runningView(), { cancelRun: vi.fn().mockRejectedValue(new ApiError(404, problem)) });

    click(element, 'button.cancel');
    await flush(element);

    expect(textOf(element)).toContain('There is no run run_x');
    expect(text(element, '.run-state')).toBe('running');
    expect((find(element, 'button.cancel') as HTMLButtonElement).disabled).toBe(false);
  });

  it('stops following when the cancel finds the run ended', async () => {
    const { element } = await open(runningView(), { cancelRun: vi.fn().mockResolvedValue(runView('finished', { outcome: 'pass' })) });
    const source = FakeEventSource.last;

    click(element, 'button.cancel');
    await flush(element);

    expect(source.closed).toBe(true);
    expect(text(element, '.run-state')).toBe('finished');
  });
});

describe('wb-run-detail: a run that has ended', () => {
  it('does not follow it: one read, no stream, no poll', async () => {
    vi.useFakeTimers();
    const { element, methods } = await open(runView('finished', { outcome: 'pass', counts: counts({ total: 1, finished: 1, pass: 1 }) }));

    await vi.advanceTimersByTimeAsync(5000);

    expect(FakeEventSource.all).toHaveLength(0);
    expect(methods['getRun']).toHaveBeenCalledTimes(1);
    expect(text(element, '.run-state')).toBe('finished');
    expect(text(element, '.run-outcome')).toBe('pass');
    expect(find(element, 'progress.run-progress')).toBeUndefined();
  });

  it.each(['stopped', 'failed', 'incomplete'] as const)('does not follow a run that is %s', async (state) => {
    await open(runView(state));

    expect(FakeEventSource.all).toHaveLength(0);
  });

  it('says that an incomplete run has no result, and that a check sent nothing', async () => {
    const incomplete = await open(runView('incomplete', { report: false, effectiveConfig: false, log: false }));
    expect(text(incomplete.element, '.run-state')).toBe('incomplete');
    expect(textOf(incomplete.element)).toContain('has no result');
    document.body.innerHTML = '';

    const check = await open(runView('finished', { mode: 'check', outcome: 'pass' }));
    expect(text(check.element, '.run-meta')).toContain('nothing was sent');
  });

  it('colours the state of a finished run by its outcome', async () => {
    const { element } = await open(runView('finished', { outcome: 'error' }));

    expect(find(element, '.run-state')?.classList.contains('bad')).toBe(true);
    expect(text(element, '.run-outcome')).toBe('error');
  });

  it('colours the states of the TestScripts and the numbers by the outcome: green, red, and grey for a skip', async () => {
    const outcomes = ['pass', 'fail', 'error', 'skip'] as const;
    const { element } = await open(
      runView('finished', {
        outcome: 'error',
        counts: counts({ total: 4, finished: 4, pass: 1, fail: 1, skip: 2 }),
        testScripts: outcomes.map((outcome, i) => testScript(i, 'finished', { outcome })),
      }),
    );

    const tones = ['ok', 'bad', 'bad', 'neutral'];
    for (const pill of ['.state', '.outcome']) {
      const shown = findAll(element, '.testscript').map((row) => row.querySelector(pill)?.classList);
      expect(shown.map((classes, i) => classes?.contains(tones[i] as string))).toEqual([true, true, true, true]);
    }
    expect(findAll(element, '.counts span').map((n) => [n.textContent, n.className])).toEqual([
      ['1 pass', 'ok'],
      ['1 fail', 'bad'],
      ['0 error', 'zero'],
      ['2 skip', 'neutral'],
    ]);
  });

  it('shows the state of a run that failed with the reason the runner gave', async () => {
    const { element } = await open(runView('failed', { error: 'Cannot read the configuration' }));

    expect(text(element, '.run-state')).toBe('failed');
    expect(text(element, '.run-error')).toContain('Cannot read the configuration');
  });

  it('shows why the run cannot be read, with the workbench´s words', async () => {
    const problem = { type: 'urn:testrunner:problem:not-found', title: 'Not found', status: 404, detail: 'There is no run run_x' };
    const element = mount<WbRunDetail>('wb-run-detail', { api: fakeApi({ getRun: vi.fn().mockRejectedValue(new ApiError(404, problem)) }), runId: 'run_x' });
    await flush(element);

    expect(textOf(element)).toContain('There is no run run_x');
    expect(find(element, '.run-id')).toBeUndefined();
  });

  it('keeps the feed of a run whose events it followed after it has ended', async () => {
    const { element } = await open(runningView(), { getRun: vi.fn().mockResolvedValueOnce(runningView()).mockResolvedValue(runView('finished', { outcome: 'pass' })) });

    FakeEventSource.last.emit(runEvent(1, 'action-finished', 'GET Patient/1: 200'));
    FakeEventSource.last.emit(runEvent(2, 'run-finished', 'Run finished'));
    await flush(element);

    expect(findAll(element, 'ul.feed li').map((li) => li.textContent)).toEqual(['GET Patient/1: 200', 'Run finished']);
  });
});

describe('wb-run-detail: what a TestScript did', () => {
  const finishedWith = (...testScripts: RunView['testScripts']) =>
    runView('finished', { outcome: 'fail', counts: counts({ total: testScripts.length, finished: testScripts.length }), testScripts });

  it('lists the phases of a TestScript that has finished, each with its kind, name and outcome, in an expandable details', async () => {
    const view = finishedWith(
      testScript(0, 'finished', {
        outcome: 'fail',
        durationMs: 1500,
        phases: [
          phase({ kind: 'setup', name: 'create the patient', outcome: 'pass', actions: [action({ kind: 'operation', description: 'POST Patient' })] }),
          phase({ kind: 'test', name: 'read', outcome: 'fail', actions: [action({ description: 'The status is 200', outcome: 'fail', message: 'Expected 200 but was 404' })] }),
          phase({ kind: 'teardown', name: 'delete', outcome: 'skip', messages: [{ text: 'Nothing to delete', warning: false }] }),
        ],
      }),
      testScript(1, 'finished', { outcome: 'pass', phases: [] }),
    );
    const { element } = await open(view);

    const rows = findAll(element, '.testscript');
    const details = rows[0]?.querySelector('details.phases') as HTMLDetailsElement;
    expect(details.open).toBe(false);
    expect(details.querySelector('summary')?.textContent).toBe('3 phases');
    const phases = [...details.querySelectorAll('.phase')];
    expect(phases.map((p) => [p.querySelector('.phase-kind')?.textContent, p.querySelector('.phase-name')?.textContent, p.querySelector('.outcome')?.textContent])).toEqual([
      ['setup', 'create the patient', 'pass'],
      ['test', 'read', 'fail'],
      ['teardown', 'delete', 'skip'],
    ]);
    expect(phases[2]?.querySelector('ul.messages li .message-text')?.textContent).toBe('Nothing to delete');
    expect(textOf(rows[0] as HTMLElement)).toContain('1.5 s');
    expect(rows[1]?.querySelector('details.phases')).toBeNull();
  });

  it('shows no phases for a TestScript that is not finished', async () => {
    const { element } = await open(runView('running', { testScripts: [testScript(0, 'running', { phases: [phase()] }), testScript(1, 'waiting')] }));

    expect(findAll(element, 'details.phases')).toHaveLength(0);
  });

  it('shows the actions: kind, description, outcome, message as text, and a warning as such', async () => {
    const view = finishedWith(
      testScript(0, 'finished', {
        outcome: 'pass',
        phases: [
          phase({
            actions: [
              action({ kind: 'operation', description: 'GET Patient/1', outcome: 'pass' }),
              action({ description: 'The status is 200', outcome: 'fail', message: 'Expected 200 but was 404' }),
              action({ description: 'The resource is valid', outcome: 'pass', warning: true, message: 'A deprecated element is in use' }),
              action({ description: 'Skipped', outcome: 'skip' }),
            ],
          }),
        ],
      }),
    );
    const { element } = await open(view);

    const actions = findAll(element, '.action');
    expect(actions.map((a) => [a.querySelector('.action-kind')?.textContent, a.querySelector('.description')?.textContent, a.querySelector('.outcome')?.textContent])).toEqual([
      ['operation', 'GET Patient/1', 'pass'],
      ['assert', 'The status is 200', 'fail'],
      ['assert', 'The resource is valid', 'pass'],
      ['assert', 'Skipped', 'skip'],
    ]);
    expect(actions[1]?.querySelector('.outcome')?.classList.contains('bad')).toBe(true);
    expect(actions[1]?.querySelector('.message')?.textContent).toBe('Expected 200 but was 404');
    expect(actions.map((a) => a.classList.contains('warn'))).toEqual([false, false, true, false]);
    expect(actions[2]?.querySelector('.message')?.classList.contains('warn')).toBe(true);
    expect(actions[0]?.querySelector('.message')).toBeNull();
  });

  it('shows everything the run says as text: names, descriptions, messages, files and servers that look like markup', async () => {
    const view = finishedWith(
      testScript(0, 'finished', {
        name: HOSTILE,
        file: HOSTILE,
        suite: HOSTILE,
        servers: [HOSTILE],
        outcome: 'fail',
        phases: [phase({ name: HOSTILE, messages: [{ text: `${HOSTILE} [REQ-0009]`, warning: false, requestId: 'REQ-0009' }], actions: [action({ description: HOSTILE, message: HOSTILE, requestId: 'REQ-0001' })] })],
      }),
    );
    const { element } = await open(view, { runExchange: vi.fn().mockResolvedValue(exchange({ request: HOSTILE, response: HOSTILE, error: HOSTILE })) });
    click(element, '.action button.request-id');
    click(element, '.messages button.request-id');
    await flush(element);

    expect(injected(element)).toHaveLength(0);
    const shown = textOf(element);
    expect(shown.split(HOSTILE).length - 1).toBeGreaterThanOrEqual(9);
    expect(find(element, '.action .description')?.textContent).toBe(HOSTILE);
    expect(find(element, 'pre.request')?.textContent).toBe(HOSTILE);
  });
});

describe('wb-run-detail: the exchange behind a request id', () => {
  const withRequest = (requestId: string | undefined = 'REQ-0001') =>
    runView('finished', {
      outcome: 'pass',
      counts: counts({ total: 1, finished: 1, pass: 1 }),
      testScripts: [testScript(0, 'finished', { outcome: 'pass', phases: [phase({ actions: [action({ kind: 'operation', description: 'GET Patient/1', requestId }), action({ description: 'The status is 200' })] })] })],
    });

  it('has a button with the id for an action that has one, and none for one that has none', async () => {
    const { element } = await open(withRequest());

    const buttons = findAll<HTMLButtonElement>(element, 'button.request-id');
    expect(buttons.map((b) => b.textContent)).toEqual(['REQ-0001']);
    expect(findAll(element, '.action')[1]?.querySelector('button.request-id')).toBeNull();
    expect(find(element, '.exchange')).toBeUndefined();
  });

  it('loads the exchange of the run when the button is clicked and shows request and response as text under the action', async () => {
    const runExchange = vi.fn().mockResolvedValue(exchange());
    const { element } = await open(withRequest(), { runExchange });

    click(element, 'button.request-id');
    await flush(element);

    expect(runExchange).toHaveBeenCalledExactlyOnceWith(RUN, 'REQ-0001');
    const panel = find(findAll(element, '.action')[0] as HTMLElement, '.exchange') as HTMLElement;
    expect(panel.querySelector('pre.request')?.textContent).toBe('GET /Patient/1 HTTP/1.1\nAccept: application/fhir+json');
    expect(panel.querySelector('pre.response')?.textContent).toBe('HTTP/1.1 200 OK\n\n{"resourceType":"Patient"}');
    expect(panel.querySelector('pre.error')).toBeNull();
    expect(find(element, 'button.request-id')?.getAttribute('aria-expanded')).toBe('true');
  });

  it('shows the error of the exchange when there is one', async () => {
    const { element } = await open(withRequest(), { runExchange: vi.fn().mockResolvedValue(exchange({ response: '', error: 'java.net.ConnectException: Connection refused' })) });

    click(element, 'button.request-id');
    await flush(element);

    expect(find(element, '.exchange pre.error')?.textContent).toBe('java.net.ConnectException: Connection refused');
  });

  it('toggles the panel, and does not load the exchange again', async () => {
    const runExchange = vi.fn().mockResolvedValue(exchange());
    const { element } = await open(withRequest(), { runExchange });

    click(element, 'button.request-id');
    await flush(element);
    click(element, 'button.request-id');
    await flush(element);
    expect(find(element, '.exchange')).toBeUndefined();
    click(element, 'button.request-id');
    await flush(element);

    expect(find(element, '.exchange pre.request')).toBeDefined();
    expect(runExchange).toHaveBeenCalledTimes(1);
  });

  it('says that it loads while the exchange is on its way', async () => {
    let answer!: (value: RawExchange) => void;
    const runExchange = vi.fn().mockReturnValue(new Promise<RawExchange>((resolve) => (answer = resolve)));
    const { element } = await open(withRequest(), { runExchange });

    click(element, 'button.request-id');
    await flush(element);
    expect(text(element, '.exchange')).toContain('Loading REQ-0001');
    expect(find(element, '.exchange pre.request')).toBeUndefined();

    answer(exchange());
    await flush(element);
    expect(find(element, '.exchange pre.request')).toBeDefined();
  });

  it('shows why an exchange cannot be shown, and tries again at the next opening', async () => {
    const problem = { type: 'urn:testrunner:problem:not-found', title: 'Not found', status: 404, detail: 'The run has no exchange REQ-0001' };
    const runExchange = vi.fn().mockRejectedValueOnce(new ApiError(404, problem)).mockResolvedValue(exchange());
    const { element } = await open(withRequest(), { runExchange });

    click(element, 'button.request-id');
    await flush(element);
    expect(text(element, '.exchange')).toContain('The run has no exchange REQ-0001');

    click(element, 'button.request-id');
    click(element, 'button.request-id');
    await flush(element);

    expect(runExchange).toHaveBeenCalledTimes(2);
    expect(find(element, '.exchange pre.request')).toBeDefined();
  });
});

describe('wb-run-detail: the messages of a phase', () => {
  const failedAutocreate: PhaseMessageView = { text: "Fixture 'p' could not be created (REQ-0003): HTTP 422", warning: false, requestId: 'REQ-0003', fixture: 'p' };
  const withMessages = (...messages: PhaseMessageView[]) =>
    runView('finished', {
      outcome: 'error',
      counts: counts({ total: 1, finished: 1, error: 1 }),
      testScripts: [testScript(0, 'finished', { outcome: 'error', phases: [phase({ kind: 'setup', name: 'setup', outcome: 'error', messages })] })],
    });

  it('shows a message as text, with a button for the request it is about', async () => {
    const { element } = await open(withMessages(failedAutocreate));

    const item = find(element, 'ul.messages li') as HTMLElement;
    expect(item.querySelector('.message-text')?.textContent).toBe(failedAutocreate.text);
    expect([...item.querySelectorAll('button.request-id')].map((b) => b.textContent)).toEqual(['REQ-0003']);
    expect(item.querySelector('.pill.warn')).toBeNull();
  });

  it('loads the exchange when the button is clicked, shows it under the message, and hides it again', async () => {
    const runExchange = vi.fn().mockResolvedValue(exchange({ id: 'REQ-0003', request: 'POST /Patient HTTP/1.1', response: 'HTTP/1.1 422 Unprocessable Entity', error: '' }));
    const { element } = await open(withMessages(failedAutocreate, { text: 'Another message', warning: false }), { runExchange });

    click(element, 'ul.messages li button.request-id');
    await flush(element);

    expect(runExchange).toHaveBeenCalledExactlyOnceWith(RUN, 'REQ-0003');
    const items = findAll(element, 'ul.messages li');
    expect(items[0]?.querySelector('.exchange pre.request')?.textContent).toBe('POST /Patient HTTP/1.1');
    expect(items[0]?.querySelector('.exchange pre.response')?.textContent).toBe('HTTP/1.1 422 Unprocessable Entity');
    expect(items[1]?.querySelector('.exchange')).toBeNull();

    click(element, 'ul.messages li button.request-id');
    await flush(element);
    expect(find(element, '.exchange')).toBeUndefined();
  });

  it('opens the file of the fixture a message is about, or says why there is none', async () => {
    const use = { testScript: testScript(0).file, fixtureId: 'p', places: [] };
    const listFixtures = vi.fn().mockResolvedValue([{ file: 'Patient-other.json', usedBy: [{ ...use, fixtureId: 'q' }] }, { file: 'Patient-p1.json', usedBy: [use] }]);
    const { element } = await open(withMessages(failedAutocreate), { listFixtures });

    click(element, 'ul.messages button.open-fixture');
    await flush(element);

    const suite = testScript(0).suite;
    expect(listFixtures).toHaveBeenCalledExactlyOnceWith(suite);
    expect(window.location.hash).toBe(`#/author/${suite}/fixtures/Patient-p1.json`);
    expect(find(element, '.fixture-note')).toBeUndefined();

    listFixtures.mockResolvedValue([]);
    click(element, 'ul.messages button.open-fixture');
    await flush(element);
    expect(text(element, '.fixture-note')).toContain('it is contained in the TestScript, or the suite has changed');

    listFixtures.mockRejectedValue(new Error('no such suite'));
    click(element, 'ul.messages button.open-fixture');
    await flush(element);
    expect(text(element, '.fixture-note')).toContain('no such suite');
  });

  it('marks a warning, and has no button for a message that is about no request', async () => {
    const { element } = await open(withMessages({ text: "Ignored while reading the TestScript: unknown element 'x' [REQ-0001]", warning: true }));

    expect(find(element, 'ul.messages li')?.className).toBe('warn');
    expect(find(element, 'ul.messages li .pill.warn')?.textContent).toBe('warning');
    expect(findAll(element, 'ul.messages button')).toHaveLength(0);
  });

  it('shows hostile text as text', async () => {
    const { element } = await open(withMessages({ text: `${HOSTILE}<script>alert(1)</script>`, warning: false }));

    expect(injected(element)).toHaveLength(0);
    expect(find(element, 'ul.messages li .message-text')?.textContent).toBe(`${HOSTILE}<script>alert(1)</script>`);
  });
});

describe('wb-run-detail: the files of the run', () => {
  const ended = (change: Partial<RunView> = {}) => runView('finished', { outcome: 'pass', ...change });

  it('shows the report in a frame that may do nothing, and a link that opens the same address', async () => {
    const { element } = await open(ended());
    expect(find(element, 'iframe.report')).toBeUndefined();

    click(element, 'button.show-report');
    await flush(element);

    const frame = find<HTMLIFrameElement>(element, 'iframe.report') as HTMLIFrameElement;
    expect(frame.getAttribute('sandbox')).toBe('');
    expect(frame.hasAttribute('allow')).toBe(false);
    expect(frame.getAttribute('src')).toBe(`/api/v1/runs/${RUN}/report`);
    expect(frame.getAttribute('title')).toContain(RUN);
    const link = find<HTMLAnchorElement>(element, 'a.report-link') as HTMLAnchorElement;
    expect(link.getAttribute('href')).toBe(`/api/v1/runs/${RUN}/report`);
    expect(link.getAttribute('target')).toBe('_blank');
    expect(link.getAttribute('rel')).toBe('noopener');
  });

  it('hides the frame again, and never gives it an allow- token', async () => {
    const { element } = await open(ended());

    click(element, 'button.show-report');
    await flush(element);
    expect(find(element, 'iframe.report')?.getAttribute('sandbox')).toBe('');
    click(element, 'button.show-report');
    await flush(element);

    expect(find(element, 'iframe.report')).toBeUndefined();
    expect(element.shadowRoot?.innerHTML).not.toContain('allow-');
  });

  it('encodes the id in the report address', async () => {
    const { element } = await open(ended({ id: 'run a/b' }));

    click(element, 'button.show-report');
    await flush(element);

    expect(find(element, 'iframe.report')?.getAttribute('src')).toBe('/api/v1/runs/run%20a%2Fb/report');
  });

  it('shows the effective configuration as text, with how the command line repeats the run', async () => {
    const config = `testrunner:\n  note: ${HOSTILE}\n  token: \${API_TOKEN}\n`;
    const runEffectiveConfig = vi.fn().mockResolvedValue(config);
    const { element } = await open(ended(), { runEffectiveConfig });
    expect(find(element, 'pre.effective-config')).toBeUndefined();

    click(element, 'button.show-config');
    await flush(element);

    expect(runEffectiveConfig).toHaveBeenCalledExactlyOnceWith(RUN);
    expect(find(element, 'pre.effective-config')?.textContent).toBe(config);
    expect(textOf(element)).toContain('java -jar testrunner-app.jar --config=effective-config.yml');
    expect(injected(element)).toHaveLength(0);

    click(element, 'button.show-config');
    await flush(element);
    expect(find(element, 'pre.effective-config')).toBeUndefined();
  });

  it('shows the log as text', async () => {
    const log = `12:00:01 INFO started\n12:00:02 WARN ${HOSTILE}\n`;
    const runLog = vi.fn().mockResolvedValue(log);
    const { element } = await open(ended(), { runLog });

    click(element, 'button.show-log');
    await flush(element);

    expect(runLog).toHaveBeenCalledExactlyOnceWith(RUN);
    expect(find(element, 'pre.run-log')?.textContent).toBe(log);
    expect(injected(element)).toHaveLength(0);
    click(element, 'button.show-log');
    await flush(element);
    expect(find(element, 'pre.run-log')).toBeUndefined();
  });

  it('shows why a file cannot be read, and does not show an empty panel', async () => {
    const problem = { type: 'urn:testrunner:problem:not-found', title: 'Not found', status: 404, detail: 'The run has no log' };
    const { element } = await open(ended(), { runLog: vi.fn().mockRejectedValue(new ApiError(404, problem)) });

    click(element, 'button.show-log');
    await flush(element);

    expect(textOf(element)).toContain('The run has no log');
    expect(find(element, 'pre.run-log')).toBeUndefined();
    expect(find(element, 'button.show-log')?.getAttribute('aria-expanded')).toBe('false');
  });

  it('has a button only for a file the run has', async () => {
    const all = await open(ended());
    expect(['button.show-report', 'a.report-link', 'button.show-config', 'button.show-log'].map((s) => find(all.element, s) !== undefined)).toEqual([true, true, true, true]);
    document.body.innerHTML = '';

    const none = await open(ended({ report: false, effectiveConfig: false, log: false }));
    expect(['button.show-report', 'a.report-link', 'button.show-config', 'button.show-log'].map((s) => find(none.element, s) !== undefined)).toEqual([false, false, false, false]);
    document.body.innerHTML = '';

    const onlyLog = await open(ended({ report: false, effectiveConfig: false, log: true }));
    expect(['button.show-report', 'button.show-config', 'button.show-log'].map((s) => find(onlyLog.element, s) !== undefined)).toEqual([false, false, true]);
  });

  it('has the buttons of the files of a run of the command line only for those it has', async () => {
    const { element } = await open(runView('incomplete', { report: false, effectiveConfig: true, log: false }));

    expect(find(element, 'button.show-report')).toBeUndefined();
    expect(find(element, 'button.show-config')).toBeDefined();
    expect(find(element, 'button.show-log')).toBeUndefined();
  });

  it('offers the files when the run has ended after it was followed', async () => {
    const running = runView('running', { report: false, log: false, counts: counts({ total: 1 }), testScripts: [testScript(0, 'running')] });
    const { element } = await open(running, { getRun: vi.fn().mockResolvedValueOnce(running).mockResolvedValue(runView('finished', { outcome: 'pass' })) });
    expect(find(element, 'button.show-report')).toBeUndefined();

    FakeEventSource.last.emit(runEvent(1, 'run-finished', 'Done', { outcome: 'pass' }));
    await flush(element);

    expect(find(element, 'button.show-report')).toBeDefined();
    expect(find(element, 'button.show-log')).toBeDefined();
  });
});
