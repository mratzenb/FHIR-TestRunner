import { afterEach, beforeEach, describe, expect, it, vi, type Mock } from 'vitest';
import type { GenerationView } from '../src/api/types';
import { applyEvent, followGeneration, initialRun, runFromView, type EventSourceLike, type RunState } from '../src/lib/follow';

class FakeEventSource implements EventSourceLike {
  static last: FakeEventSource | undefined;
  readonly listeners = new Map<string, (event: MessageEvent<string>) => void>();
  onerror: ((event: Event) => void) | null = null;
  closed = false;
  constructor(readonly url: string) {
    FakeEventSource.last = this;
  }
  addEventListener(type: string, listener: (event: MessageEvent<string>) => void): void {
    this.listeners.set(type, listener);
  }
  close(): void {
    this.closed = true;
  }
  emit(type: string, data: unknown): void {
    this.listeners.get(type)?.({ data: JSON.stringify(data) } as MessageEvent<string>);
  }
}

function view(state: GenerationView['state'], change: Partial<GenerationView> = {}): GenerationView {
  return { id: 'GEN-1', generator: 'exchange', suite: 'AT', state, startedAt: 'now', progress: [], ...change };
}

const event = (sequence: number, type: string, message: string, extra: object = {}) => ({ sequence, type, generation: 'GEN-1', message, ...extra });

const getter = () => vi.fn<(id: string) => Promise<GenerationView>>();

describe('applyEvent', () => {
  it('follows a generation from its start to its draft', () => {
    let run = initialRun('GEN-1');
    run = applyEvent(run, event(1, 'generation-started', 'Started'));
    run = applyEvent(run, event(2, 'generation-progress', 'Choosing the assertions', { fraction: 0.4 }));
    expect(run).toMatchObject({ status: 'running', messages: ['Started', 'Choosing the assertions'], fraction: 0.4 });

    run = applyEvent(run, event(3, 'generation-finished', 'Done', { draftId: 'DRAFT-1' }));
    expect(run).toMatchObject({ status: 'finished', draftId: 'DRAFT-1', fraction: 1 });
  });

  it('ends in failed with the message, or in cancelled', () => {
    expect(applyEvent(initialRun('g'), event(1, 'generation-failed', 'The generator broke'))).toMatchObject({ status: 'failed', error: 'The generator broke' });
    expect(applyEvent(initialRun('g'), event(1, 'generation-stopped', 'Cancelled')).status).toBe('cancelled');
  });

  it('takes the state of a view as it is', () => {
    expect(runFromView(view('finished', { draftId: 'D', progress: ['a', 'b'], fraction: 1 }), 'polling')).toEqual({
      id: 'GEN-1', status: 'finished', messages: ['a', 'b'], fraction: 1, draftId: 'D', error: undefined, via: 'polling',
    });
  });
});

describe('followGeneration', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    FakeEventSource.last = undefined;
  });
  afterEach(() => vi.useRealTimers());

  function follow(options: { eventSource?: boolean; getGeneration?: Mock<(id: string) => Promise<GenerationView>> } = {}) {
    const changes: RunState[] = [];
    const errors: unknown[] = [];
    const getGeneration = options.getGeneration ?? vi.fn<(id: string) => Promise<GenerationView>>().mockResolvedValue(view('running'));
    const stop = followGeneration('GEN-1', { onChange: (run) => changes.push(run), onError: (e) => errors.push(e) }, {
      api: { getGeneration },
      eventSource: options.eventSource === false ? undefined : (url) => new FakeEventSource(url),
      pollMillis: 500,
    });
    return { changes, errors, getGeneration, stop };
  }

  it('opens the event stream of the generation and follows its events', async () => {
    const { changes, getGeneration } = follow({ getGeneration: getter().mockResolvedValue(view('finished', { draftId: 'DRAFT-1', progress: ['Started', 'Done'] })) });
    const source = FakeEventSource.last as FakeEventSource;

    expect(source.url).toBe('/api/v1/generations/GEN-1/events');
    source.emit('generation-started', event(1, 'generation-started', 'Started'));
    source.emit('generation-progress', event(2, 'generation-progress', 'Half', { fraction: 0.5 }));
    expect(changes.at(-1)).toMatchObject({ status: 'running', messages: ['Started', 'Half'], fraction: 0.5, via: 'events' });

    source.emit('generation-finished', event(3, 'generation-finished', 'Done', { draftId: 'DRAFT-1' }));
    // the server completes the stream after the last event: it is closed, or EventSource would reconnect
    expect(source.closed).toBe(true);
    expect(changes.at(-1)).toMatchObject({ status: 'finished', draftId: 'DRAFT-1' });
    await vi.advanceTimersByTimeAsync(0);
    expect(getGeneration).toHaveBeenCalledExactlyOnceWith('GEN-1');
  });

  it('ignores an event it has seen and one that is not JSON', () => {
    const { changes } = follow();
    const source = FakeEventSource.last as FakeEventSource;

    source.emit('generation-progress', event(2, 'generation-progress', 'Once'));
    source.emit('generation-progress', event(2, 'generation-progress', 'Once'));
    source.listeners.get('generation-progress')?.({ data: 'not json' } as MessageEvent<string>);

    expect(changes).toHaveLength(1);
  });

  it('falls back to polling every 500 ms when the stream fails, until the generation ends', async () => {
    const getGeneration = getter().mockResolvedValueOnce(view('running', { progress: ['a'] })).mockResolvedValueOnce(view('running', { progress: ['a', 'b'] })).mockResolvedValue(view('finished', { draftId: 'D' }));
    const { changes } = follow({ getGeneration });
    const source = FakeEventSource.last as FakeEventSource;

    source.onerror?.(new Event('error'));
    expect(source.closed).toBe(true);
    await vi.advanceTimersByTimeAsync(0);
    expect(getGeneration).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(500);
    expect(getGeneration).toHaveBeenCalledTimes(2);
    await vi.advanceTimersByTimeAsync(500);
    expect(getGeneration).toHaveBeenCalledTimes(3);
    await vi.advanceTimersByTimeAsync(5000);

    expect(getGeneration).toHaveBeenCalledTimes(3);
    expect(changes.at(-1)).toMatchObject({ status: 'finished', draftId: 'D', via: 'polling' });
  });

  it('polls where there is no EventSource at all', async () => {
    const { changes, getGeneration } = follow({ eventSource: false, getGeneration: getter().mockResolvedValue(view('cancelled')) });

    await vi.advanceTimersByTimeAsync(0);

    expect(getGeneration).toHaveBeenCalledTimes(1);
    expect(changes.at(-1)).toMatchObject({ status: 'cancelled', via: 'polling' });
  });

  it('reports a poll that fails, and stops', async () => {
    const { errors, getGeneration } = follow({ eventSource: false, getGeneration: getter().mockRejectedValue(new Error('gone')) });

    await vi.advanceTimersByTimeAsync(2000);

    expect(errors).toHaveLength(1);
    expect(getGeneration).toHaveBeenCalledTimes(1);
  });

  it('stops following when asked: no more polls, no more events', async () => {
    const { changes, stop, getGeneration } = follow({ eventSource: false });
    await vi.advanceTimersByTimeAsync(0);
    const seen = changes.length;

    stop();
    await vi.advanceTimersByTimeAsync(5000);

    expect(getGeneration).toHaveBeenCalledTimes(1);
    expect(changes).toHaveLength(seen);
  });
});
