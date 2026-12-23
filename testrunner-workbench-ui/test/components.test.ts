import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { ApiClient } from '../src/api/client';
import { ApiError } from '../src/api/client';
import type { EvaluationRequest, EvaluationView, ExchangeView, ServerProfile } from '../src/api/types';
import type { WbEvaluation } from '../src/ui/evaluation';
import type { WbExplore } from '../src/ui/explore';
import type { WbProblem } from '../src/ui/problem';

// CodeMirror needs a layout engine; a stand-in is enough to test the views around it
vi.mock('../src/ui/editor', () => {
  customElements.define('wb-editor', class extends HTMLElement {});
  return {};
});

await import('../src/ui/problem');
await import('../src/ui/evaluation');
await import('../src/ui/explore');
await import('../src/ui/exchange');

const exchange: ExchangeView = {
  id: 'REQ-0001',
  serverId: 'local',
  method: 'GET',
  url: 'http://localhost:8080/fhir/Patient/1',
  at: '2026-12-23T10:00:00Z',
  durationMillis: 12,
  request: { headers: [], body: { format: 'none', length: 0, text: true, content: '', truncated: false } },
  response: {
    status: 200,
    reason: 'OK',
    httpVersion: 'HTTP/1.1',
    headers: [{ name: 'content-type', value: 'application/fhir+json' }],
    body: { format: 'json', length: 20, text: true, content: '{"resourceType":"Patient"}', truncated: false },
  },
};

function evaluation(expression: string, texts: string[]): EvaluationView {
  return {
    kind: 'fhirpath',
    expression,
    version: 'R4',
    values: texts.map((text) => ({ type: 'string', text })),
    totalCount: texts.length,
    truncated: false,
    notes: [],
  };
}

function deferred<T>() {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>((res) => (resolve = res));
  return { promise, resolve };
}

async function settle(element: { updateComplete: Promise<unknown> }): Promise<void> {
  await element.updateComplete;
  await Promise.resolve();
  await element.updateComplete;
}

function mount<T extends HTMLElement>(tag: string, props: Partial<T> = {}): T {
  const element = document.createElement(tag) as T;
  Object.assign(element, props);
  document.body.appendChild(element);
  return element;
}

function type(input: HTMLInputElement, value: string): void {
  input.value = value;
  input.dispatchEvent(new Event('input', { bubbles: true }));
}

describe('wb-problem', () => {
  afterEach(() => (document.body.innerHTML = ''));

  it('shows the title and every message as text', async () => {
    const problem = mount<WbProblem>('wb-problem');
    problem.failure = { kind: 'validation', title: 'Validation', messages: ['one <b>x</b>', 'two'] };
    await settle(problem);

    const root = problem.shadowRoot as ShadowRoot;
    expect(root.querySelector('strong')?.textContent).toBe('Validation');
    expect([...root.querySelectorAll('li')].map((li) => li.textContent)).toEqual(['one <b>x</b>', 'two']);
    expect(root.querySelector('b')).toBeNull();
  });

  it('shows nothing without a failure', async () => {
    const problem = mount<WbProblem>('wb-problem');
    await settle(problem);

    expect(problem.shadowRoot?.textContent?.trim()).toBe('');
  });
});

describe('wb-evaluation', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => {
    vi.useRealTimers();
    document.body.innerHTML = '';
  });

  function start(evaluate: (request: EvaluationRequest) => Promise<EvaluationView>) {
    const element = mount<WbEvaluation>('wb-evaluation');
    element.api = { evaluate } as unknown as ApiClient;
    element.exchange = exchange;
    return element;
  }

  it('evaluates what is typed once the typing has paused, on the exchange', async () => {
    const evaluate = vi.fn().mockResolvedValue(evaluation('Patient.id', ['1']));
    const element = start(evaluate);
    await settle(element);

    const input = element.shadowRoot?.querySelector('input') as HTMLInputElement;
    type(input, 'Patient');
    type(input, 'Patient.id');
    await vi.advanceTimersByTimeAsync(300);
    await settle(element);

    expect(evaluate).toHaveBeenCalledExactlyOnceWith({
      exchangeId: 'REQ-0001',
      target: 'response',
      kind: 'fhirpath',
      expression: 'Patient.id',
      version: undefined,
    });
    expect(element.shadowRoot?.textContent).toContain('1 found');
  });

  it('shows the reason an expression cannot be evaluated, and what it found if nothing', async () => {
    const element = start(vi.fn().mockResolvedValue({ ...evaluation('x', []), error: 'The type FHIR.boolean is not valid' }));
    await settle(element);

    type(element.shadowRoot?.querySelector('input') as HTMLInputElement, 'x');
    await vi.advanceTimersByTimeAsync(300);
    await settle(element);

    expect(element.shadowRoot?.querySelector('.box.bad')?.textContent).toContain('The type FHIR.boolean is not valid');
  });

  it('never lets a slow answer to an earlier expression replace the one on the screen', async () => {
    const first = deferred<EvaluationView>();
    const evaluate = vi.fn().mockReturnValueOnce(first.promise).mockResolvedValueOnce(evaluation('second', ['new']));
    const element = start(evaluate);
    await settle(element);
    const input = element.shadowRoot?.querySelector('input') as HTMLInputElement;

    type(input, 'first');
    await vi.advanceTimersByTimeAsync(300);
    type(input, 'second');
    await vi.advanceTimersByTimeAsync(300);
    await settle(element);
    first.resolve(evaluation('first', ['old']));
    await settle(element);

    expect(evaluate).toHaveBeenCalledTimes(2);
    expect(element.shadowRoot?.textContent).toContain('new');
    expect(element.shadowRoot?.textContent).not.toContain('old');
  });

  it('shows a problem of the request in the words of the workbench', async () => {
    const problem = { type: 'urn:testrunner:problem:evaluation-timeout', title: 'x', status: 422, detail: 'The evaluation took longer than 5 s' };
    const element = start(vi.fn().mockRejectedValue(new ApiError(422, problem)));
    await settle(element);

    type(element.shadowRoot?.querySelector('input') as HTMLInputElement, 'loop');
    await vi.advanceTimersByTimeAsync(300);
    await settle(element);

    const banner = element.shadowRoot?.querySelector('wb-problem') as WbProblem;
    await settle(banner);
    expect(banner.shadowRoot?.textContent).toContain('The evaluation took longer than 5 s');
  });
});

describe('wb-explore', () => {
  afterEach(() => (document.body.innerHTML = ''));

  const server: ServerProfile = { id: 'local', name: 'Local', baseUrl: 'http://localhost:8080/fhir', headers: {} };

  it('points to the servers page while there is no server', async () => {
    const element = mount<WbExplore>('wb-explore', { api: { listServers: vi.fn().mockResolvedValue([]) } as unknown as ApiClient });
    await vi.waitFor(() => expect(element.api.listServers).toHaveBeenCalled());
    await settle(element);

    expect(element.shadowRoot?.querySelector('a')?.getAttribute('href')).toBe('#/servers');
  });

  it('sends the request of the form to the chosen server and shows the exchange', async () => {
    const sendRequest = vi.fn().mockResolvedValue(exchange);
    const element = mount<WbExplore>('wb-explore', { api: { listServers: vi.fn().mockResolvedValue([server]), sendRequest } as unknown as ApiClient });
    await vi.waitFor(() => expect(element.servers).toHaveLength(1));
    await settle(element);

    type(element.shadowRoot?.querySelector('input.mono') as HTMLInputElement, 'Patient/1');
    (element.shadowRoot?.querySelector('button.primary') as HTMLButtonElement).click();
    await vi.waitFor(() => expect(sendRequest).toHaveBeenCalled());
    await settle(element);

    expect(sendRequest).toHaveBeenCalledWith({ serverId: 'local', method: 'GET', path: 'Patient/1', headers: {}, body: undefined });
    expect(element.shadowRoot?.querySelector('wb-exchange')).not.toBeNull();
    expect(element.shadowRoot?.querySelector('wb-evaluation')).not.toBeNull();
    expect(element.shadowRoot?.querySelector('wb-assertion')).not.toBeNull();
  });

  it('shows what the workbench said when the server does not answer', async () => {
    const problem = { type: 'urn:testrunner:problem:server-unreachable', title: 'x', status: 502, detail: 'no response', requestId: 'REQ-0009' };
    const element = mount<WbExplore>('wb-explore', {
      api: { listServers: vi.fn().mockResolvedValue([server]), sendRequest: vi.fn().mockRejectedValue(new ApiError(502, problem)) } as unknown as ApiClient,
    });
    await vi.waitFor(() => expect(element.servers).toHaveLength(1));
    await settle(element);

    (element.shadowRoot?.querySelector('button.primary') as HTMLButtonElement).click();
    await vi.waitFor(() => expect(element.failure).toBeDefined());
    await settle(element);

    expect(element.failure?.title).toBe('The server does not answer');
    expect(element.failure?.messages).toContain('The request is REQ-0009 in the communication log.');
    expect(element.shadowRoot?.querySelector('wb-exchange')).toBeNull();
  });
});
