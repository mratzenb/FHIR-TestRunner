import type { RunCounts, RunEvent, RunView, StartRun } from '../api/types';
import type { EventSourceFactory, EventSourceLike } from './follow';
import type { Pill } from './validation';

export type { RunEvent };

export type RunState = RunView['state'];

/** How many events the activity feed keeps: the last ones. */
export const FEED_LIMIT = 200;

/** The names of the events of `GET /runs/{id}/events`; the last three end the run. */
export const RUN_EVENT_NAMES = ['run-started', 'testscript-started', 'action-finished', 'testscript-finished', 'run-finished', 'run-stopped', 'run-failed'] as const;

/** One line of the activity feed. */
export interface FeedEntry {
  sequence: number;
  type: string;
  message: string;
  at: string;
  outcome?: string;
  warning?: boolean;
}

/** What a person sees of a run that is followed: how far it is, what it said, and the run itself as the workbench last showed it. */
export interface LiveRun {
  id: string;
  state: RunState;
  counts: RunCounts;
  feed: FeedEntry[];
  outcome?: string;
  error?: string;
  /** The TestScripts with their phases, as `GET /runs/{id}` last said. */
  view?: RunView;
  via: 'events' | 'polling';
}

/** Whether a run in this state is still on its way, so that it is followed. */
export function isActive(state: string | undefined): boolean {
  return state === 'running' || state === 'stopping';
}

export const NO_COUNTS: RunCounts = { total: 0, running: 0, finished: 0, pass: 0, fail: 0, error: 0, skip: 0 };

export function initialLive(id: string): LiveRun {
  return { id, state: 'running', counts: NO_COUNTS, feed: [], via: 'events' };
}

/** The run as its view says it; the feed and the way it is followed are kept from `previous`. */
export function liveFromView(view: RunView, previous?: LiveRun, via?: LiveRun['via']): LiveRun {
  return {
    id: view.id,
    state: view.state,
    counts: view.counts,
    feed: previous?.feed ?? [],
    outcome: view.outcome,
    error: view.error,
    view,
    via: via ?? previous?.via ?? 'events',
  };
}

function entryOf(event: RunEvent): FeedEntry {
  const entry: FeedEntry = { sequence: event.sequence, type: event.type, message: event.message, at: event.at };
  if (event.outcome !== undefined) entry.outcome = event.outcome;
  if (event.warning) entry.warning = true;
  return entry;
}

/**
 * The run after an event: the counts the event carries, the event as the newest line of the feed (the last {@link FEED_LIMIT}
 * are kept) and, for the three events that end a run, its state. `stopping` is no event: the workbench answers a cancel with it,
 * and it stays until the run ends.
 */
export function applyRunEvent(run: LiveRun, event: RunEvent): LiveRun {
  const next: LiveRun = { ...run, counts: event.counts, feed: [...run.feed, entryOf(event)].slice(-FEED_LIMIT) };
  switch (event.type) {
    case 'run-finished':
      return { ...next, state: 'finished', outcome: event.outcome ?? run.outcome };
    case 'run-stopped':
      return { ...next, state: 'stopped', outcome: event.outcome ?? run.outcome };
    case 'run-failed':
      return { ...next, state: 'failed', error: event.message };
    default:
      return next;
  }
}

export interface RunFollowOptions {
  api: { getRun(id: string): Promise<RunView> };
  /** Without one, or if it fails, the run is polled. */
  eventSource?: EventSourceFactory;
  pollMillis?: number;
  base?: string;
  /** The run as it is now: one that has ended is not followed at all, and its counts and TestScripts are where the follow starts. */
  initial?: RunView;
}

export interface RunListener {
  onChange(run: LiveRun): void;
  onError(error: unknown): void;
}

/**
 * Follows a run to its end: by server-sent events, and by polling `GET /runs/{id}` while it is `running` or `stopping` when there
 * is no `EventSource` or its connection fails. A TestScript that starts or finishes makes the view be read again (one read at a
 * time), so that its row and phases are there. The stream is closed at the first event that ends the run – the server completes it
 * then, which `EventSource` would otherwise answer by reconnecting – and the run is read once more, for what it ended with. Returns
 * the function that stops following.
 */
export function followRun(id: string, listener: RunListener, options: RunFollowOptions): () => void {
  const pollMillis = options.pollMillis ?? 500;
  const base = options.base ?? '/api/v1';
  let stopped = false;
  let run = options.initial ? liveFromView(options.initial) : initialLive(id);
  let lastSequence = 0;
  let source: EventSourceLike | undefined;
  let timer: ReturnType<typeof setTimeout> | undefined;
  let refreshing = false;
  let refreshAgain = false;

  const update = (next: LiveRun): void => {
    run = next;
    listener.onChange(run);
  };
  const closeSource = (): void => {
    source?.close();
    source = undefined;
  };
  const stop = (): void => {
    stopped = true;
    closeSource();
    if (timer !== undefined) clearTimeout(timer);
    timer = undefined;
  };

  if (options.initial && !isActive(options.initial.state)) {
    stopped = true;
    return stop;
  }

  // after the event that ended it: the view has the result as the workbench keeps it
  const reconcile = async (): Promise<void> => {
    try {
      const view = await options.api.getRun(id);
      if (stopped) return;
      const ended = !isActive(view.state);
      const read = liveFromView(view, run);
      update({ ...read, state: ended ? view.state : run.state, counts: ended ? view.counts : run.counts, outcome: view.outcome ?? run.outcome, error: view.error ?? run.error });
    } catch {
      // the event has said how it ended
    }
  };

  // while it runs only the TestScripts come from the view: how far the run is, the events say
  const refreshView = async (): Promise<void> => {
    if (refreshing) {
      refreshAgain = true;
      return;
    }
    refreshing = true;
    try {
      do {
        refreshAgain = false;
        const view = await options.api.getRun(id);
        if (stopped || !isActive(run.state)) return;
        update({ ...run, view });
      } while (refreshAgain);
    } catch {
      // the next event asks again
    } finally {
      refreshing = false;
    }
  };

  const poll = async (): Promise<void> => {
    timer = undefined;
    if (stopped) return;
    try {
      const view = await options.api.getRun(id);
      if (stopped) return;
      update(liveFromView(view, run, 'polling'));
      if (isActive(view.state)) timer = setTimeout(() => void poll(), pollMillis);
    } catch (e) {
      if (stopped) return;
      stop();
      listener.onError(e);
    }
  };

  const startPolling = (): void => {
    closeSource();
    run = { ...run, via: 'polling' };
    void poll();
  };

  if (!options.eventSource) {
    startPolling();
    return stop;
  }
  try {
    source = options.eventSource(`${base}/runs/${encodeURIComponent(id)}/events`);
  } catch {
    startPolling();
    return stop;
  }
  for (const name of RUN_EVENT_NAMES) {
    source.addEventListener(name, (message) => {
      if (stopped || !isActive(run.state)) return;
      let event: RunEvent;
      try {
        event = JSON.parse(message.data) as RunEvent;
      } catch {
        return;
      }
      if (typeof event.sequence === 'number') {
        if (event.sequence <= lastSequence) return;
        lastSequence = event.sequence;
      }
      update(applyRunEvent(run, { ...event, type: name }));
      if (!isActive(run.state)) {
        closeSource();
        void reconcile();
      } else if (name === 'testscript-started' || name === 'testscript-finished') {
        void refreshView();
      }
    });
  }
  source.onerror = () => {
    if (stopped || !isActive(run.state)) return;
    startPolling();
  };
  return stop;
}

/** How an outcome of a TestScript, phase, action or run is shown. */
export function outcomePill(outcome: string | undefined): Pill {
  switch (outcome) {
    case 'pass':
      return { tone: 'ok', label: 'pass' };
    case 'fail':
      return { tone: 'bad', label: 'fail' };
    case 'error':
      return { tone: 'bad', label: 'error' };
    case 'skip':
      return { tone: 'warn', label: 'skip' };
    default:
      return { tone: 'neutral', label: outcome ?? 'none' };
  }
}

/** How the state of a run is shown; a run that has finished is coloured by its outcome, and one without any is ok. */
export function runStatePill(state: string, outcome?: string): Pill {
  switch (state) {
    case 'running':
      return { tone: 'neutral', label: 'running' };
    case 'stopping':
      return { tone: 'warn', label: 'stopping' };
    case 'finished':
      return { tone: outcome === undefined ? 'ok' : outcomePill(outcome).tone, label: 'finished' };
    case 'stopped':
      return { tone: 'warn', label: 'stopped' };
    case 'failed':
      return { tone: 'bad', label: 'failed' };
    case 'incomplete':
      return { tone: 'warn', label: 'incomplete' };
    default:
      return { tone: 'warn', label: state };
  }
}

/** The state of a TestScript while the run is on its way; its outcome is shown on its own. */
export function testScriptStatePill(state: string): Pill {
  return { tone: 'neutral', label: state };
}

/** The values of a field that takes globs: separated by a comma or a line, trimmed, none empty. */
export function parseGlobs(text: string): string[] {
  return text
    .split(/[,\n]/)
    .map((glob) => glob.trim())
    .filter((glob) => glob !== '');
}

/** 800 ms, 1.2 s, 2 min 05 s, 1 h 02 min; nothing for a run that has no duration yet. */
export function formatSpan(millis: number | undefined): string {
  if (millis === undefined || !Number.isFinite(millis) || millis < 0) return '';
  if (millis < 1000) return `${Math.round(millis)} ms`;
  if (millis < 60_000) return `${(millis / 1000).toFixed(1)} s`;
  const seconds = Math.round(millis / 1000);
  if (seconds < 3600) return `${Math.floor(seconds / 60)} min ${String(seconds % 60).padStart(2, '0')} s`;
  return `${Math.floor(seconds / 3600)} h ${String(Math.floor((seconds % 3600) / 60)).padStart(2, '0')} min`;
}

/** The time a run started as the person's own clock shows it; what is no time stays as it is. */
export function formatStarted(startedAt: string): string {
  const time = new Date(startedAt);
  return Number.isNaN(time.getTime()) ? startedAt : time.toLocaleString();
}

/** "2 of 5 TestScripts ended: 2 pass, 0 fail, 0 error, 0 skip". */
export function describeCounts(counts: RunCounts): string {
  return `${counts.finished} of ${counts.total} TestScripts ended: ${counts.pass} pass, ${counts.fail} fail, ${counts.error} error, ${counts.skip} skip`;
}

/** How far a run is, 0 to 1. */
export function fractionDone(counts: RunCounts): number {
  return counts.total > 0 ? Math.min(1, counts.finished / counts.total) : 0;
}

/** A piece of a message: text, or the request id of an exchange the run can show. */
export type MessagePart = { text: string } | { requestId: string };

const REQUEST_ID = /\bREQ-\d+\b/g;

/** A message split at every request id in it (`[REQ-0003]`), so that a view can make a button of the id and leave the rest as text. */
export function splitRequestIds(message: string): MessagePart[] {
  const parts: MessagePart[] = [];
  let from = 0;
  for (const match of message.matchAll(REQUEST_ID)) {
    if (match.index > from) parts.push({ text: message.slice(from, match.index) });
    parts.push({ requestId: match[0] });
    from = match.index + match[0].length;
  }
  if (from < message.length) parts.push({ text: message.slice(from) });
  return parts;
}

/** What the start form holds; the numbers and the globs are as typed. */
export interface RunForm {
  suites: readonly string[];
  /** The server profile of the run; none for each suite's own. */
  server: string;
  mode: string;
  testScripts: string;
  tests: string;
  parallelism: string;
  timeoutSeconds: string;
  testScriptTimeoutSeconds: string;
  failFast: boolean;
  /** `''` for the default, else `true` or `false`. */
  validate: string;
  /** The environment variables a server profile refers to and the environment does not have. */
  missingEnvironment: readonly string[];
  /** What the person typed for them, by name. */
  secrets: Readonly<Record<string, string>>;
}

function wholeNumber(text: string): number | undefined {
  if (text.trim() === '') return undefined;
  const number = Number(text);
  return Number.isInteger(number) ? number : undefined;
}

/** The request the form stands for: a field that is empty is absent (the runner's default), and a secret is sent only for a missing variable that was given a value. */
export function buildStartRun(form: RunForm): StartRun {
  const options: StartRun['options'] = {};
  const parallelism = wholeNumber(form.parallelism);
  if (parallelism !== undefined) options.parallelism = parallelism;
  const timeout = wholeNumber(form.timeoutSeconds);
  if (timeout !== undefined) options.timeoutSeconds = timeout;
  const testScriptTimeout = wholeNumber(form.testScriptTimeoutSeconds);
  if (testScriptTimeout !== undefined) options.testScriptTimeoutSeconds = testScriptTimeout;
  if (form.failFast) options.failFast = true;
  if (form.validate === 'true' || form.validate === 'false') options.validateTestScripts = form.validate === 'true';

  const secrets: Record<string, string> = {};
  for (const name of form.missingEnvironment) {
    const value = form.secrets[name];
    if (value !== undefined && value !== '') secrets[name] = value;
  }

  const request: StartRun = {
    suites: [...form.suites],
    mode: form.mode === 'check' ? 'check' : 'run',
    testScripts: parseGlobs(form.testScripts),
    tests: parseGlobs(form.tests),
    options,
    secrets,
  };
  if (form.server !== '') request.server = form.server;
  return request;
}
