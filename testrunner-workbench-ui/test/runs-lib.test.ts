import { afterEach, beforeEach, describe, expect, it, vi, type Mock } from 'vitest';
import type { RunView } from '../src/api/types';
import {
  FEED_LIMIT,
  applyRunEvent,
  buildStartRun,
  followRun,
  formatSpan,
  formatStarted,
  fractionDone,
  initialLive,
  isActive,
  liveFromView,
  outcomeCounts,
  outcomePill,
  parseGlobs,
  runStatePill,
  testScriptStatePill,
  type LiveRun,
  type RunForm,
} from '../src/lib/runs';
import { FakeEventSource, RUN, counts, runEvent, runView, testScript } from './run-samples';

describe('applyRunEvent', () => {
  it('takes the counts of the event and adds its message to the feed', () => {
    let run = initialLive(RUN);
    run = applyRunEvent(run, runEvent(1, 'run-started', 'Run started', { counts: counts({ total: 3 }) }));
    run = applyRunEvent(run, runEvent(2, 'testscript-started', 'Script 0 started', { counts: counts({ total: 3, running: 1 }), index: 0 }));
    run = applyRunEvent(run, runEvent(3, 'action-finished', 'GET Patient: 200', { counts: counts({ total: 3, running: 1 }), outcome: 'pass' }));

    expect(run.state).toBe('running');
    expect(run.counts).toEqual(counts({ total: 3, running: 1 }));
    expect(run.feed.map((e) => e.message)).toEqual(['Run started', 'Script 0 started', 'GET Patient: 200']);
    expect(run.feed[2]).toMatchObject({ sequence: 3, type: 'action-finished', outcome: 'pass' });
  });

  it('keeps the last 200 events of the feed, newest last', () => {
    let run = initialLive(RUN);
    for (let i = 1; i <= FEED_LIMIT + 50; i++) run = applyRunEvent(run, runEvent(i, 'action-finished', `action ${i}`));

    expect(FEED_LIMIT).toBe(200);
    expect(run.feed).toHaveLength(200);
    expect(run.feed[0]?.message).toBe('action 51');
    expect(run.feed.at(-1)?.message).toBe('action 250');
  });

  it('marks an assertion that holds with something to say as a warning', () => {
    const run = applyRunEvent(initialLive(RUN), runEvent(1, 'action-finished', 'holds, but', { warning: true }));

    expect(run.feed[0]?.warning).toBe(true);
  });

  it('ends in finished, with the outcome of the run', () => {
    const run = applyRunEvent(initialLive(RUN), runEvent(9, 'run-finished', 'Done', { outcome: 'fail', counts: counts({ total: 2, finished: 2, pass: 1, fail: 1 }) }));

    expect(run).toMatchObject({ state: 'finished', outcome: 'fail' });
    expect(run.counts.finished).toBe(2);
  });

  it('ends in stopped when it was cancelled, and in failed with the message when the runner failed', () => {
    expect(applyRunEvent(initialLive(RUN), runEvent(9, 'run-stopped', 'Cancelled')).state).toBe('stopped');
    expect(applyRunEvent(initialLive(RUN), runEvent(9, 'run-failed', 'The runner broke'))).toMatchObject({ state: 'failed', error: 'The runner broke' });
  });

  it('stays stopping while the events go on: the cancel said it, no event does', () => {
    const stopping: LiveRun = { ...initialLive(RUN), state: 'stopping' };

    expect(applyRunEvent(stopping, runEvent(5, 'action-finished', 'x')).state).toBe('stopping');
    expect(applyRunEvent(stopping, runEvent(6, 'run-stopped', 'Cancelled')).state).toBe('stopped');
    expect(applyRunEvent(stopping, runEvent(6, 'run-finished', 'Done')).state).toBe('finished');
  });

  it('does not change the run it was given', () => {
    const run = initialLive(RUN);

    applyRunEvent(run, runEvent(1, 'run-started', 'x'));

    expect(run.feed).toEqual([]);
  });
});

describe('liveFromView', () => {
  it('takes the state of a view as it is and keeps the feed and the way of following', () => {
    const before = applyRunEvent({ ...initialLive(RUN), via: 'polling' }, runEvent(1, 'run-started', 'Started'));

    const live = liveFromView(runView('failed', { error: 'boom', counts: counts({ total: 4 }) }), before);

    expect(live).toMatchObject({ id: RUN, state: 'failed', error: 'boom', counts: counts({ total: 4 }), via: 'polling' });
    expect(live.feed).toBe(before.feed);
    expect(live.view?.id).toBe(RUN);
  });

  it('knows which states are still on their way', () => {
    expect(['running', 'stopping'].every(isActive)).toBe(true);
    expect(['finished', 'stopped', 'failed', 'incomplete', undefined].some(isActive)).toBe(false);
  });
});

describe('followRun', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    FakeEventSource.all = [];
  });
  afterEach(() => vi.useRealTimers());

  const getter = () => vi.fn<(id: string) => Promise<RunView>>();

  function follow(options: { eventSource?: boolean; getRun?: Mock<(id: string) => Promise<RunView>>; initial?: RunView } = {}) {
    const changes: LiveRun[] = [];
    const errors: unknown[] = [];
    const getRun = options.getRun ?? getter().mockResolvedValue(runView('running'));
    const stop = followRun(RUN, { onChange: (run) => changes.push(run), onError: (e) => errors.push(e) }, {
      api: { getRun },
      eventSource: options.eventSource === false ? undefined : FakeEventSource.factory,
      pollMillis: 500,
      initial: options.initial,
    });
    return { changes, errors, getRun, stop };
  }

  it('opens the event stream of the run and follows its events', async () => {
    const { changes } = follow();
    const source = FakeEventSource.last;

    expect(source.url).toBe(`/api/v1/runs/${RUN}/events`);
    source.emit(runEvent(1, 'run-started', 'Started', { counts: counts({ total: 2 }) }));
    source.emit(runEvent(2, 'testscript-started', 'Script 0', { counts: counts({ total: 2, running: 1 }) }));

    expect(changes.at(-1)).toMatchObject({ state: 'running', via: 'events', counts: counts({ total: 2, running: 1 }) });
    expect(changes.at(-1)?.feed.map((e) => e.message)).toEqual(['Started', 'Script 0']);
  });

  it('listens to all seven events of a run by name', () => {
    follow();

    expect([...FakeEventSource.last.listeners.keys()]).toEqual(['run-started', 'testscript-started', 'action-finished', 'testscript-finished', 'run-finished', 'run-stopped', 'run-failed']);
  });

  it('closes the stream at the event that ends the run and reads the run once more', async () => {
    const finished = runView('finished', { outcome: 'pass', counts: counts({ total: 2, finished: 2, pass: 2 }), testScripts: [testScript(0, 'finished', { outcome: 'pass' })] });
    const { changes, getRun } = follow({ getRun: getter().mockResolvedValue(finished) });
    const source = FakeEventSource.last;

    source.emit(runEvent(1, 'run-started', 'Started'));
    source.emit(runEvent(2, 'run-finished', 'Done', { outcome: 'pass' }));

    // the server completes the stream after the last event: it is closed, or EventSource would reconnect
    expect(source.closed).toBe(true);
    expect(changes.at(-1)).toMatchObject({ state: 'finished', outcome: 'pass' });
    expect(changes.at(-1)?.view).toBeUndefined();
    expect(getRun).toHaveBeenCalledExactlyOnceWith(RUN);
    await vi.advanceTimersByTimeAsync(0);

    expect(getRun).toHaveBeenCalledTimes(1);
    expect(changes.at(-1)).toMatchObject({ state: 'finished', outcome: 'pass', counts: finished.counts });
    expect(changes.at(-1)?.view?.testScripts).toHaveLength(1);
    expect(changes.at(-1)?.feed.map((e) => e.message)).toEqual(['Started', 'Done']);
  });

  it.each([
    ['run-stopped', 'stopped'],
    ['run-failed', 'failed'],
  ] as const)('%s ends the stream as well, in the state %s', async (type, state) => {
    const { changes } = follow({ getRun: getter().mockResolvedValue(runView(state, { error: type === 'run-failed' ? 'boom' : undefined })) });
    const source = FakeEventSource.last;

    source.emit(runEvent(1, type, 'Over'));
    await vi.advanceTimersByTimeAsync(0);

    expect(source.closed).toBe(true);
    expect(changes.at(-1)?.state).toBe(state);
  });

  it('keeps what the event said when the run cannot be read after it', async () => {
    const { changes } = follow({ getRun: getter().mockRejectedValue(new Error('gone')) });

    FakeEventSource.last.emit(runEvent(1, 'run-failed', 'The runner broke'));
    await vi.advanceTimersByTimeAsync(0);

    expect(changes.at(-1)).toMatchObject({ state: 'failed', error: 'The runner broke' });
  });

  it('ignores an event it has seen, one that is not JSON, and whatever comes after the end', () => {
    const { changes } = follow();
    const source = FakeEventSource.last;

    source.emit(runEvent(2, 'action-finished', 'Once'));
    source.emit(runEvent(2, 'action-finished', 'Once'));
    source.emit(runEvent(1, 'action-finished', 'Older'));
    source.listeners.get('action-finished')?.({ data: 'not json' } as MessageEvent<string>);
    expect(changes).toHaveLength(1);

    source.emit(runEvent(3, 'run-finished', 'Done'));
    source.emit(runEvent(4, 'action-finished', 'Too late'));
    expect(changes.at(-1)?.feed.map((e) => e.message)).toEqual(['Once', 'Done']);
  });

  it('reads the view again when a TestScript starts or finishes, one read at a time', async () => {
    let answer: (view: RunView) => void = () => undefined;
    const getRun = getter().mockImplementation(() => new Promise<RunView>((resolve) => (answer = resolve)));
    const { changes } = follow({ getRun });
    const source = FakeEventSource.last;

    source.emit(runEvent(1, 'testscript-started', 'Script 0', { index: 0 }));
    source.emit(runEvent(2, 'testscript-finished', 'Script 0 done', { index: 0 }));
    source.emit(runEvent(3, 'testscript-started', 'Script 1', { index: 1 }));
    source.emit(runEvent(4, 'action-finished', 'an action'));
    expect(getRun).toHaveBeenCalledTimes(1);

    answer(runView('running', { testScripts: [testScript(0, 'finished'), testScript(1, 'running')] }));
    await vi.advanceTimersByTimeAsync(0);
    // what happened in the meantime asks once more
    expect(getRun).toHaveBeenCalledTimes(2);
    answer(runView('running', { testScripts: [testScript(0, 'finished'), testScript(1, 'finished')] }));
    await vi.advanceTimersByTimeAsync(0);

    expect(getRun).toHaveBeenCalledTimes(2);
    expect(changes.at(-1)?.view?.testScripts.map((t) => t.state)).toEqual(['finished', 'finished']);
    // the events say how far the run is, not the view that was read in between
    expect(changes.at(-1)?.feed).toHaveLength(4);
  });

  it('does not let a view that was read before the end replace the result', async () => {
    let answer: (view: RunView) => void = () => undefined;
    const getRun = getter().mockImplementationOnce(() => new Promise<RunView>((resolve) => (answer = resolve))).mockResolvedValue(runView('finished', { outcome: 'pass' }));
    const { changes } = follow({ getRun });
    const source = FakeEventSource.last;

    source.emit(runEvent(1, 'testscript-finished', 'Script 0 done'));
    source.emit(runEvent(2, 'run-finished', 'Done', { outcome: 'pass' }));
    await vi.advanceTimersByTimeAsync(0);
    answer(runView('running'));
    await vi.advanceTimersByTimeAsync(0);

    expect(changes.at(-1)).toMatchObject({ state: 'finished', outcome: 'pass' });
  });

  it('falls back to polling every 500 ms while the run is running or stopping, until it ends', async () => {
    const getRun = getter()
      .mockResolvedValueOnce(runView('running', { counts: counts({ total: 2, finished: 0 }) }))
      .mockResolvedValueOnce(runView('stopping', { counts: counts({ total: 2, finished: 1 }) }))
      .mockResolvedValue(runView('stopped', { counts: counts({ total: 2, finished: 1 }) }));
    const { changes } = follow({ getRun });
    const source = FakeEventSource.last;

    source.onerror?.(new Event('error'));
    expect(source.closed).toBe(true);
    await vi.advanceTimersByTimeAsync(0);
    expect(getRun).toHaveBeenCalledTimes(1);
    expect(changes.at(-1)).toMatchObject({ state: 'running', via: 'polling' });
    await vi.advanceTimersByTimeAsync(500);
    expect(getRun).toHaveBeenCalledTimes(2);
    expect(changes.at(-1)?.state).toBe('stopping');
    await vi.advanceTimersByTimeAsync(500);
    expect(getRun).toHaveBeenCalledTimes(3);
    await vi.advanceTimersByTimeAsync(5000);

    expect(getRun).toHaveBeenCalledTimes(3);
    expect(changes.at(-1)).toMatchObject({ state: 'stopped', via: 'polling' });
  });

  it('keeps the feed it has when it falls back to polling', async () => {
    const { changes } = follow({ getRun: getter().mockResolvedValue(runView('finished')) });
    FakeEventSource.last.emit(runEvent(1, 'run-started', 'Started'));

    FakeEventSource.last.onerror?.(new Event('error'));
    await vi.advanceTimersByTimeAsync(0);

    expect(changes.at(-1)?.feed.map((e) => e.message)).toEqual(['Started']);
  });

  it('polls where there is no EventSource at all', async () => {
    const { changes, getRun } = follow({ eventSource: false, getRun: getter().mockResolvedValue(runView('finished')) });

    await vi.advanceTimersByTimeAsync(0);

    expect(FakeEventSource.all).toHaveLength(0);
    expect(getRun).toHaveBeenCalledTimes(1);
    expect(changes.at(-1)).toMatchObject({ state: 'finished', via: 'polling' });
  });

  it('polls when the event source cannot be made', async () => {
    const getRun = getter().mockResolvedValue(runView('finished'));
    const changes: LiveRun[] = [];
    followRun(RUN, { onChange: (run) => changes.push(run), onError: () => undefined }, {
      api: { getRun },
      eventSource: () => {
        throw new Error('no EventSource');
      },
    });

    await vi.advanceTimersByTimeAsync(0);

    expect(changes.at(-1)?.via).toBe('polling');
  });

  it('does not follow a run that has ended: no stream, no poll', async () => {
    const { changes, getRun } = follow({ initial: runView('finished') });

    await vi.advanceTimersByTimeAsync(5000);

    expect(FakeEventSource.all).toHaveLength(0);
    expect(getRun).not.toHaveBeenCalled();
    expect(changes).toEqual([]);
  });

  it.each(['stopped', 'failed', 'incomplete'] as const)('does not follow a run that is %s either', async (state) => {
    follow({ initial: runView(state) });

    expect(FakeEventSource.all).toHaveLength(0);
  });

  it('follows a run that is stopping, from the counts of the view it starts with', () => {
    const { changes } = follow({ initial: runView('stopping', { counts: counts({ total: 5, finished: 2, pass: 2 }) }) });
    const source = FakeEventSource.last;

    source.emit(runEvent(7, 'action-finished', 'still going', { counts: counts({ total: 5, finished: 3, pass: 3 }) }));

    expect(changes.at(-1)).toMatchObject({ state: 'stopping', counts: counts({ total: 5, finished: 3, pass: 3 }) });
  });

  it('reports a poll that fails, and stops', async () => {
    const { errors, getRun } = follow({ eventSource: false, getRun: getter().mockRejectedValue(new Error('gone')) });

    await vi.advanceTimersByTimeAsync(2000);

    expect(errors).toHaveLength(1);
    expect(getRun).toHaveBeenCalledTimes(1);
  });

  it('stops following when asked: no more polls, no more events', async () => {
    const { changes, stop, getRun } = follow({ eventSource: false });
    await vi.advanceTimersByTimeAsync(0);
    const seen = changes.length;

    stop();
    await vi.advanceTimersByTimeAsync(5000);

    expect(getRun).toHaveBeenCalledTimes(1);
    expect(changes).toHaveLength(seen);
  });

  it('stops listening to the stream when asked', () => {
    const { changes, stop } = follow();

    stop();
    FakeEventSource.last.emit(runEvent(1, 'action-finished', 'x'));

    expect(FakeEventSource.last.closed).toBe(true);
    expect(changes).toEqual([]);
  });
});

describe('pills', () => {
  it('shows an outcome: pass ok, fail and error bad, skip neutral', () => {
    expect(outcomePill('pass')).toEqual({ tone: 'ok', label: 'pass' });
    expect(outcomePill('fail')).toEqual({ tone: 'bad', label: 'fail' });
    expect(outcomePill('error')).toEqual({ tone: 'bad', label: 'error' });
    expect(outcomePill('skip')).toEqual({ tone: 'neutral', label: 'skip' });
  });

  it('does not call an outcome it does not know ok', () => {
    expect(outcomePill('surprise')).toEqual({ tone: 'neutral', label: 'surprise' });
    expect(outcomePill(undefined).tone).not.toBe('ok');
  });

  it('shows a state: running neutral, stopping warn, stopped warn, failed bad, incomplete warn', () => {
    expect(runStatePill('running')).toEqual({ tone: 'neutral', label: 'running' });
    expect(runStatePill('stopping')).toEqual({ tone: 'warn', label: 'stopping' });
    expect(runStatePill('stopped')).toEqual({ tone: 'warn', label: 'stopped' });
    expect(runStatePill('failed')).toEqual({ tone: 'bad', label: 'failed' });
    expect(runStatePill('incomplete')).toEqual({ tone: 'warn', label: 'incomplete' });
  });

  it('colours a run that has finished by its outcome, and says finished', () => {
    expect(runStatePill('finished', 'pass')).toEqual({ tone: 'ok', label: 'finished' });
    expect(runStatePill('finished', 'fail')).toEqual({ tone: 'bad', label: 'finished' });
    expect(runStatePill('finished', 'error')).toEqual({ tone: 'bad', label: 'finished' });
    expect(runStatePill('finished', 'skip')).toEqual({ tone: 'neutral', label: 'finished' });
    expect(runStatePill('finished')).toEqual({ tone: 'ok', label: 'finished' });
  });

  it('treats a state it does not know as a warning, with its own words', () => {
    expect(runStatePill('paused')).toEqual({ tone: 'warn', label: 'paused' });
  });

  it('colours the state of a TestScript by its outcome, once it has one', () => {
    expect(['waiting', 'running'].map((s) => testScriptStatePill(s))).toEqual([
      { tone: 'neutral', label: 'waiting' },
      { tone: 'neutral', label: 'running' },
    ]);
    expect(['pass', 'fail', 'error', 'skip'].map((outcome) => testScriptStatePill('finished', outcome).tone)).toEqual(['ok', 'bad', 'bad', 'neutral']);
  });
});

describe('parseGlobs', () => {
  it('splits at commas and at lines, trims, and drops what is empty', () => {
    expect(parseGlobs('Patient-*.json, Observation-*\n  *-search  ,, \n')).toEqual(['Patient-*.json', 'Observation-*', '*-search']);
    expect(parseGlobs('a\r\nb')).toEqual(['a', 'b']);
  });

  it('has none for nothing', () => {
    expect(parseGlobs('')).toEqual([]);
    expect(parseGlobs(' , \n ')).toEqual([]);
  });

  it('keeps a glob that has a space inside', () => {
    expect(parseGlobs('read a patient, b')).toEqual(['read a patient', 'b']);
  });
});

describe('formatSpan', () => {
  it('writes milliseconds, seconds, minutes and hours', () => {
    expect(formatSpan(0)).toBe('0 ms');
    expect(formatSpan(800)).toBe('800 ms');
    expect(formatSpan(1200)).toBe('1.2 s');
    expect(formatSpan(59_000)).toBe('59.0 s');
    expect(formatSpan(125_000)).toBe('2 min 05 s');
    expect(formatSpan(3_720_000)).toBe('1 h 02 min');
  });

  it('writes nothing for what has no duration', () => {
    expect(formatSpan(undefined)).toBe('');
    expect(formatSpan(-5)).toBe('');
    expect(formatSpan(Number.NaN)).toBe('');
  });
});

describe('formatStarted', () => {
  it('shows a time as the clock of the person does', () => {
    const shown = formatStarted('2026-12-23T10:00:00Z');

    expect(shown).toBe(new Date('2026-12-23T10:00:00Z').toLocaleString());
    expect(shown).not.toBe('2026-12-23T10:00:00Z');
  });

  it('leaves what is no time as it is', () => {
    expect(formatStarted('yesterday')).toBe('yesterday');
  });
});

describe('outcomeCounts and fractionDone', () => {
  it('says how many TestScripts ended with each outcome, in its colour, and leaves a zero without one', () => {
    expect(outcomeCounts(counts({ total: 5, finished: 2, pass: 2 }))).toEqual([{ label: '2 pass', tone: 'ok' }, { label: '0 fail' }, { label: '0 error' }, { label: '0 skip' }]);
    expect(outcomeCounts(counts({ total: 7, finished: 7, pass: 1, fail: 2, error: 1, skip: 3 }))).toEqual([
      { label: '1 pass', tone: 'ok' },
      { label: '2 fail', tone: 'bad' },
      { label: '1 error', tone: 'bad' },
      { label: '3 skip', tone: 'neutral' },
    ]);
  });

  it('is the share that has ended, and 0 for a run without TestScripts', () => {
    expect(fractionDone(counts({ total: 4, finished: 1 }))).toBe(0.25);
    expect(fractionDone(counts({ total: 0 }))).toBe(0);
    expect(fractionDone(counts({ total: 2, finished: 3 }))).toBe(1);
  });
});

describe('buildStartRun', () => {
  const form = (change: Partial<RunForm> = {}): RunForm => ({
    suites: ['AT'],
    server: '',
    mode: 'run',
    testScripts: '',
    tests: '',
    parallelism: '',
    timeoutSeconds: '',
    testScriptTimeoutSeconds: '',
    failFast: false,
    validate: '',
    missingEnvironment: [],
    secrets: {},
    ...change,
  });

  it('leaves what is empty out: no server, no options, no globs, no secrets – and nothing is 0', () => {
    const request = buildStartRun(form());

    expect(request).toEqual({ suites: ['AT'], mode: 'run', testScripts: [], tests: [], options: {}, secrets: {} });
    expect('server' in request).toBe(false);
    expect(JSON.stringify(request)).not.toContain('0');
  });

  it('turns the whole form into the request', () => {
    const request = buildStartRun(
      form({
        suites: ['AT', 'Other'],
        server: 'local',
        mode: 'check',
        testScripts: 'Patient-*.json, Obs*',
        tests: 'read*\nsearch*',
        parallelism: '4',
        timeoutSeconds: '600',
        testScriptTimeoutSeconds: '60',
        failFast: true,
        validate: 'false',
      }),
    );

    expect(request).toEqual({
      suites: ['AT', 'Other'],
      server: 'local',
      mode: 'check',
      testScripts: ['Patient-*.json', 'Obs*'],
      tests: ['read*', 'search*'],
      options: { parallelism: 4, timeoutSeconds: 600, testScriptTimeoutSeconds: 60, failFast: true, validateTestScripts: false },
      secrets: {},
    });
  });

  it('says validate true as true, and the default as absent', () => {
    expect(buildStartRun(form({ validate: 'true' })).options).toEqual({ validateTestScripts: true });
    expect(buildStartRun(form({ validate: '' })).options).toEqual({});
  });

  it('sends fail fast only when it is set, and takes a number that is not a whole number as not given', () => {
    expect(buildStartRun(form({ failFast: false })).options).toEqual({});
    expect(buildStartRun(form({ parallelism: 'abc', timeoutSeconds: '1.5', testScriptTimeoutSeconds: '  ' })).options).toEqual({});
  });

  it('passes a number that is wrong on, for the workbench to say so, rather than replace it', () => {
    expect(buildStartRun(form({ parallelism: '0' })).options).toEqual({ parallelism: 0 });
  });

  it('sends secrets only for the missing variables that were given a value', () => {
    const request = buildStartRun(form({ missingEnvironment: ['API_TOKEN', 'CLIENT_SECRET', 'UNTOUCHED'], secrets: { API_TOKEN: 's3cret', CLIENT_SECRET: '', STRAY: 'not asked for' } }));

    expect(request.secrets).toEqual({ API_TOKEN: 's3cret' });
  });

  it('sends a secret as it was typed, blanks included', () => {
    expect(buildStartRun(form({ missingEnvironment: ['A'], secrets: { A: ' x y ' } })).secrets).toEqual({ A: ' x y ' });
  });

  it('sends no secret at all when nothing is missing', () => {
    expect(buildStartRun(form({ secrets: { API_TOKEN: 'typed earlier' } })).secrets).toEqual({});
  });

  it('takes any mode that is not check as run', () => {
    expect(buildStartRun(form({ mode: '' })).mode).toBe('run');
  });

  it('copies the suites: a change of the form later does not change the request', () => {
    const suites = ['AT'];
    const request = buildStartRun(form({ suites }));

    suites.push('Other');

    expect(request.suites).toEqual(['AT']);
  });
});
