import { describe, expect, it, vi } from 'vitest';
import { ApiClient, ApiError, runReportUrl } from '../src/api/client';
import type { StartRun } from '../src/api/types';
import { describeError } from '../src/lib/problems';

interface Sent {
  url: string;
  method: string;
  accept: string | undefined;
  body: unknown;
}

/** The client over a fetch that answers with `answer` as `contentType` and remembers what it was asked. */
function recording(status = 200, answer: unknown = {}, contentType = 'application/json') {
  const sent: Sent[] = [];
  const fetchFn = vi.fn((url: string, init?: RequestInit) => {
    sent.push({
      url,
      method: init?.method ?? 'GET',
      accept: (init?.headers as Record<string, string> | undefined)?.['Accept'],
      body: init?.body === undefined ? undefined : JSON.parse(init.body as string),
    });
    const text = typeof answer === 'string' ? answer : JSON.stringify(answer);
    return Promise.resolve(new Response(status === 204 ? null : text, { status, headers: { 'Content-Type': contentType } }));
  });
  return { client: new ApiClient(fetchFn), sent, fetchFn };
}

const start: StartRun = { suites: ['AT Core'], server: 'local', mode: 'run', testScripts: ['Patient-*'], tests: [], options: { parallelism: 2 }, secrets: { TOKEN: 'abc' } };

type Call = (client: ApiClient) => Promise<unknown>;

const cases: [string, Call, string, string, unknown?][] = [
  ['previewRun', (c) => c.previewRun(start), 'POST', '/api/v1/runs/preview', start],
  ['startRun', (c) => c.startRun(start), 'POST', '/api/v1/runs', start],
  ['listRuns', (c) => c.listRuns(), 'GET', '/api/v1/runs'],
  ['getRun', (c) => c.getRun('run_20261223_100000'), 'GET', '/api/v1/runs/run_20261223_100000'],
  ['getRun with an id that needs encoding', (c) => c.getRun('a b/c'), 'GET', '/api/v1/runs/a%20b%2Fc'],
  ['cancelRun', (c) => c.cancelRun('run_1'), 'POST', '/api/v1/runs/run_1/cancel'],
  ['runExchange', (c) => c.runExchange('run_1', 'REQ-0007'), 'GET', '/api/v1/runs/run_1/exchanges/REQ-0007'],
  ['runExchange with parts that need encoding', (c) => c.runExchange('a b', 'REQ/1'), 'GET', '/api/v1/runs/a%20b/exchanges/REQ%2F1'],
];

describe('ApiClient of P3', () => {
  it.each(cases)('%s asks for the right URL with the right method and body', async (_name, call, method, url, body) => {
    const { client, sent } = recording();

    await call(client);

    expect(sent).toEqual([{ url, method, accept: 'application/json', body }]);
  });

  it('answers startRun with the run the workbench started (202)', async () => {
    const { client } = recording(202, { id: 'run_1', state: 'running' });

    await expect(client.startRun(start)).resolves.toEqual({ id: 'run_1', state: 'running' });
  });

  it('returns what the workbench answered', async () => {
    const { client } = recording(200, [{ id: 'run_1', state: 'finished' }]);

    await expect(client.listRuns()).resolves.toEqual([{ id: 'run_1', state: 'finished' }]);
  });

  it('reads the raw exchange of a request id', async () => {
    const { client } = recording(200, { id: 'REQ-0007', request: 'GET /Patient', response: 'HTTP/1.1 200', error: '' });

    await expect(client.runExchange('run_1', 'REQ-0007')).resolves.toEqual({ id: 'REQ-0007', request: 'GET /Patient', response: 'HTTP/1.1 200', error: '' });
  });
});

describe('the text endpoints of a run', () => {
  it('asks for text and returns it as it is, not as JSON', async () => {
    const config = 'testrunner:\n  suites:\n    - name: "AT"\n';
    const { client, sent } = recording(200, config, 'text/plain;charset=UTF-8');

    await expect(client.runEffectiveConfig('run_1')).resolves.toBe(config);
    await expect(client.runLog('run_1')).resolves.toBe(config);

    expect(sent.map((s) => [s.method, s.url, s.body])).toEqual([
      ['GET', '/api/v1/runs/run_1/effective-config', undefined],
      ['GET', '/api/v1/runs/run_1/log', undefined],
    ]);
    expect(sent[0]?.accept).toContain('text/plain');
  });

  it('returns a text that happens to be JSON as text', async () => {
    const { client } = recording(200, '{"a":1}', 'text/plain');

    await expect(client.runLog('run_1')).resolves.toBe('{"a":1}');
  });

  it('returns an empty log as an empty text', async () => {
    const { client } = recording(200, '', 'text/plain');

    await expect(client.runLog('run_1')).resolves.toBe('');
  });

  it('turns a problem answer into an ApiError of its kind', async () => {
    const problem = { type: 'urn:testrunner:problem:not-found', title: 'Not found', status: 404, detail: 'The run run_9 has no log' };
    const { client } = recording(404, problem, 'application/problem+json');

    const error = await client.runLog('run_9').catch((e: unknown) => e);

    expect(error).toBeInstanceOf(ApiError);
    expect((error as ApiError).kind).toBe('not-found');
    expect((error as ApiError).message).toBe('The run run_9 has no log');
  });

  it('names the status when the answer is no problem', async () => {
    const { client } = recording(500, 'boom', 'text/plain');

    const error = (await client.runEffectiveConfig('run_1').catch((e: unknown) => e)) as ApiError;

    expect(error.status).toBe(500);
    expect(error.kind).toBe('http-500');
  });

  it('says that the workbench does not answer when the request fails', async () => {
    const client = new ApiClient(() => Promise.reject(new Error('connection refused')));

    const error = (await client.runLog('run_1').catch((e: unknown) => e)) as ApiError;

    expect(error.kind).toBe('unreachable');
    expect(error.message).toContain('connection refused');
  });
});

describe('problems of a run', () => {
  it('a second start is run-active (409) and says so in words', async () => {
    const problem = { type: 'urn:testrunner:problem:run-active', title: 'A run is active', status: 409, detail: 'run_1 is running' };
    const { client } = recording(409, problem);

    const error = await client.startRun(start).catch((e: unknown) => e);

    expect(error).toBeInstanceOf(ApiError);
    expect((error as ApiError).status).toBe(409);
    expect(describeError(error)).toEqual({
      kind: 'run-active',
      title: 'Another run is running',
      messages: ['Wait for it to end, or cancel it, then start this one.', 'run_1 is running'],
    });
  });

  it('a start the runner refuses is a validation problem that lists what is wrong', async () => {
    const problem = { type: 'urn:testrunner:problem:validation', title: 'Validation', status: 400, detail: 'x', problems: ['Choose at least one suite to run', 'The suite has no server'] };
    const { client } = recording(400, problem);

    const error = await client.startRun(start).catch((e: unknown) => e);

    expect(describeError(error).messages).toEqual(['Choose at least one suite to run', 'The suite has no server']);
  });
});

describe('runReportUrl', () => {
  it('is the report of the run under /api/v1, the id encoded', () => {
    expect(runReportUrl('run_20261223_100000')).toBe('/api/v1/runs/run_20261223_100000/report');
    expect(runReportUrl('a b/c?d')).toBe('/api/v1/runs/a%20b%2Fc%3Fd/report');
  });
});
