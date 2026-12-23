import type { GenerationView } from '../api/types';

/** One event of `GET /generations/{id}/events`, as its data says. */
export interface GenerationEvent {
  sequence: number;
  type: string;
  generation: string;
  message: string;
  fraction?: number;
  draftId?: string;
}

export type RunStatus = 'running' | 'finished' | 'failed' | 'cancelled';

/** What a person sees of a generation: how far it is, what it said, and where the result is once it is there. */
export interface RunState {
  id: string;
  status: RunStatus;
  messages: string[];
  fraction?: number;
  draftId?: string;
  error?: string;
  via: 'events' | 'polling';
}

export const EVENT_NAMES = ['generation-started', 'generation-progress', 'generation-finished', 'generation-failed', 'generation-stopped'] as const;

export function initialRun(id: string): RunState {
  return { id, status: 'running', messages: [], via: 'events' };
}

export function applyEvent(run: RunState, event: GenerationEvent): RunState {
  const messages = event.message ? [...run.messages, event.message] : run.messages;
  const fraction = event.fraction ?? run.fraction;
  switch (event.type) {
    case 'generation-finished':
      return { ...run, status: 'finished', messages, fraction: 1, draftId: event.draftId ?? run.draftId };
    case 'generation-failed':
      return { ...run, status: 'failed', messages, fraction, error: event.message };
    case 'generation-stopped':
      return { ...run, status: 'cancelled', messages, fraction };
    default:
      return { ...run, messages, fraction };
  }
}

export function runFromView(view: GenerationView, via: RunState['via']): RunState {
  return {
    id: view.id,
    status: view.state,
    messages: view.progress,
    fraction: view.fraction,
    draftId: view.draftId,
    error: view.error,
    via,
  };
}

/** The part of `EventSource` that is used, so that a test can stand in for it. */
export interface EventSourceLike {
  addEventListener(type: string, listener: (event: MessageEvent<string>) => void): void;
  close(): void;
  onerror: ((event: Event) => void) | null;
}

export type EventSourceFactory = (url: string) => EventSourceLike;

/** The browser's `EventSource`, or none where there is none (then the generation is polled). */
export function browserEventSource(): EventSourceFactory | undefined {
  return typeof EventSource === 'undefined' ? undefined : (url) => new EventSource(url);
}

export interface FollowOptions {
  api: { getGeneration(id: string): Promise<GenerationView> };
  /** Without one, or if it fails, the generation is polled. */
  eventSource?: EventSourceFactory;
  pollMillis?: number;
  base?: string;
}

export interface RunListener {
  onChange(run: RunState): void;
  onError(error: unknown): void;
}

/**
 * Follows a generation to its end: by server-sent events, and by polling `GET /generations/{id}` when there is no
 * `EventSource` or its connection fails. The stream is closed at the first event that ends the generation – the server
 * completes it then, which `EventSource` would otherwise answer by reconnecting. Returns the function that stops following.
 */
export function followGeneration(id: string, listener: RunListener, options: FollowOptions): () => void {
  const pollMillis = options.pollMillis ?? 500;
  const base = options.base ?? '/api/v1';
  let stopped = false;
  let run = initialRun(id);
  let lastSequence = 0;
  let source: EventSourceLike | undefined;
  let timer: ReturnType<typeof setTimeout> | undefined;

  const update = (next: RunState): void => {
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

  // after the event that ended it: the view has the draft and the error as the workbench keeps them
  const reconcile = async (): Promise<void> => {
    try {
      const view = await options.api.getGeneration(id);
      if (!stopped) update(runFromView(view, run.via));
    } catch {
      // the event has said how it ended
    }
  };

  const poll = async (): Promise<void> => {
    timer = undefined;
    if (stopped) return;
    try {
      const view = await options.api.getGeneration(id);
      if (stopped) return;
      update(runFromView(view, 'polling'));
      if (view.state === 'running') timer = setTimeout(() => void poll(), pollMillis);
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
    source = options.eventSource(`${base}/generations/${encodeURIComponent(id)}/events`);
  } catch {
    startPolling();
    return stop;
  }
  for (const name of EVENT_NAMES) {
    source.addEventListener(name, (message) => {
      if (stopped || run.status !== 'running') return;
      let event: GenerationEvent;
      try {
        event = JSON.parse(message.data) as GenerationEvent;
      } catch {
        return;
      }
      if (typeof event.sequence === 'number') {
        if (event.sequence <= lastSequence) return;
        lastSequence = event.sequence;
      }
      update(applyEvent(run, { ...event, type: name }));
      if (run.status !== 'running') {
        closeSource();
        void reconcile();
      }
    });
  }
  source.onerror = () => {
    if (stopped || run.status !== 'running') return;
    startPolling();
  };
  return stop;
}
