import type { ActionView, ListedTestScript, PhaseView, PlannedSuite, RunCounts, RunEvent, RunPreview, RunSummary, RunView, TestScriptView } from '../src/api/types';
import type { EventSourceLike } from '../src/lib/follow';

export const RUN = 'run_20261223_100000';

export const HOSTILE = '<img src=x onerror=alert(1)>';

export const counts = (change: Partial<RunCounts> = {}): RunCounts => ({ total: 0, running: 0, finished: 0, pass: 0, fail: 0, error: 0, skip: 0, ...change });

export function runView(state: RunView['state'] = 'finished', change: Partial<RunView> = {}): RunView {
  return {
    id: RUN,
    mode: 'run',
    state,
    startedAt: '2026-12-23T10:00:00Z',
    counts: counts(),
    suites: ['AT'],
    servers: ['http://localhost:8080/fhir'],
    testScripts: [],
    report: true,
    effectiveConfig: true,
    log: true,
    ...change,
  };
}

export function runSummary(id: string, state: RunSummary['state'] = 'finished', change: Partial<RunSummary> = {}): RunSummary {
  return { id, mode: 'run', state, startedAt: '2026-12-23T10:00:00Z', counts: counts(), suites: ['AT'], ...change };
}

export function testScript(index: number, state: TestScriptView['state'] = 'waiting', change: Partial<TestScriptView> = {}): TestScriptView {
  return { index, suite: 'AT', file: `TestScript-${index}.json`, name: `Script ${index}`, state, servers: ['http://localhost:8080/fhir'], phases: [], ...change };
}

export function action(change: Partial<ActionView> = {}): ActionView {
  return { kind: 'assert', description: 'The status is 200', outcome: 'pass', warning: false, ...change };
}

export function phase(change: Partial<PhaseView> = {}): PhaseView {
  return { kind: 'test', name: 'read', outcome: 'pass', durationMs: 120, assertionCount: 1, messages: [], actions: [], ...change };
}

export function runEvent(sequence: number, type: RunEvent['type'], message: string, change: Partial<RunEvent> = {}): RunEvent {
  return { sequence, type, run: RUN, at: '2026-12-23T10:00:01Z', message, counts: counts({ total: 2 }), ...change };
}

export function planned(change: Partial<PlannedSuite> = {}): PlannedSuite {
  return { name: 'AT', fhirVersion: 'R4', server: 'local', serverUrl: 'http://localhost:8080/fhir', igs: ['hl7.fhir.at.core#2.0.0'], validatorCost: 'about 40 s for the first validation', destinations: [], ...change };
}

export function listed(index: number, change: Partial<ListedTestScript> = {}): ListedTestScript {
  return { index, suite: 'AT', file: `TestScript-${index}.json`, name: `Script ${index}`, tests: ['read', 'search'], testCount: 2, destinations: [], ...change };
}

export function preview(change: Partial<RunPreview> = {}): RunPreview {
  return {
    ready: true,
    mode: 'run',
    problems: [],
    warnings: [],
    missingEnvironment: [],
    suites: [planned()],
    testScripts: [listed(0), listed(1)],
    effectiveConfig: 'testrunner:\n  suites: []\n',
    ...change,
  };
}

/** An EventSource the test drives by hand; the sources of a test are in `all`, the newest is `last`. */
export class FakeEventSource implements EventSourceLike {
  static all: FakeEventSource[] = [];
  readonly listeners = new Map<string, (event: MessageEvent<string>) => void>();
  onerror: ((event: Event) => void) | null = null;
  closed = false;
  constructor(readonly url: string) {
    FakeEventSource.all.push(this);
  }
  static get last(): FakeEventSource {
    const source = FakeEventSource.all.at(-1);
    if (!source) throw new Error('no event source was opened');
    return source;
  }
  static factory = (url: string): EventSourceLike => new FakeEventSource(url);
  addEventListener(type: string, listener: (event: MessageEvent<string>) => void): void {
    this.listeners.set(type, listener);
  }
  close(): void {
    this.closed = true;
  }
  emit(event: RunEvent): void {
    this.listeners.get(event.type)?.({ data: JSON.stringify(event) } as MessageEvent<string>);
  }
}
