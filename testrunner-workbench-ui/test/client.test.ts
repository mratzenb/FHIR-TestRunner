import { describe, expect, it, vi } from 'vitest';
import { ApiClient, ApiError } from '../src/api/client';
import { describeError } from '../src/lib/problems';

function answer(status: number, body: unknown, contentType = 'application/json'): Response {
  return new Response(body === undefined ? null : typeof body === 'string' ? body : JSON.stringify(body), {
    status,
    headers: { 'Content-Type': contentType },
  });
}

describe('ApiClient', () => {
  it('sends JSON with the cookie of the printed link and returns the parsed answer', async () => {
    const fetchFn = vi.fn().mockResolvedValue(answer(200, [{ id: 'one' }]));
    const client = new ApiClient(fetchFn);

    const servers = await client.listServers();

    expect(servers).toEqual([{ id: 'one' }]);
    expect(fetchFn).toHaveBeenCalledWith('/api/v1/servers', expect.objectContaining({ method: 'GET', credentials: 'same-origin' }));
  });

  it('sends a body as JSON and encodes what goes into the path', async () => {
    const fetchFn = vi.fn().mockResolvedValue(answer(200, { igs: [] }));
    const client = new ApiClient(fetchFn);

    await client.setSuiteIgs('a b/c', ['x']);

    const [url, init] = fetchFn.mock.calls[0] as [string, RequestInit];
    expect(url).toBe('/api/v1/suites/a%20b%2Fc/igs');
    expect(init.method).toBe('PUT');
    expect(init.body).toBe('{"igs":["x"]}');
    expect((init.headers as Record<string, string>)['Content-Type']).toBe('application/json');
  });

  it('has no content for a 204', async () => {
    const client = new ApiClient(vi.fn().mockResolvedValue(new Response(null, { status: 204 })));

    await expect(client.deleteServer('one')).resolves.toBeUndefined();
  });

  it('turns a problem into an ApiError with its kind, what is wrong and the request id', async () => {
    const problem = {
      type: 'urn:testrunner:problem:validation',
      title: 'validation',
      status: 400,
      detail: 'a; b',
      problems: ['a', 'b'],
      requestId: 'REQ-0003',
    };
    const client = new ApiClient(vi.fn().mockResolvedValue(answer(400, problem, 'application/problem+json')));

    const error = await client.createServer({ id: '', name: '', baseUrl: '', headers: {} }).catch((e: unknown) => e);

    expect(error).toBeInstanceOf(ApiError);
    const api = error as ApiError;
    expect(api.status).toBe(400);
    expect(api.kind).toBe('validation');
    expect(api.problems).toEqual(['a', 'b']);
    expect(api.requestId).toBe('REQ-0003');
    expect(api.message).toBe('a; b');
  });

  it('makes a problem of an answer that is none, and of a server that does not answer', async () => {
    const html = new ApiClient(vi.fn().mockResolvedValue(answer(500, '<html>oops</html>', 'text/html')));
    const gone = new ApiClient(vi.fn().mockRejectedValue(new TypeError('Failed to fetch')));

    const first = (await html.workbench().catch((e: unknown) => e)) as ApiError;
    const second = (await gone.workbench().catch((e: unknown) => e)) as ApiError;

    expect(first.kind).toBe('http-500');
    expect(second.kind).toBe('unreachable');
    expect(second.message).toContain('Failed to fetch');
  });
});

describe('describeError', () => {
  it('says what to do about an access token that is missing', () => {
    const failure = describeError(new ApiError(401, { type: 'urn:testrunner:problem:unauthorized', title: 'unauthorized', status: 401 }));

    expect(failure.title).toBe('Not signed in');
    expect(failure.messages[0]).toContain('link the workbench printed');
  });

  it('names the request of a server that does not answer', () => {
    const failure = describeError(
      new ApiError(502, { type: 'urn:testrunner:problem:server-unreachable', title: 'x', status: 502, detail: 'no response', requestId: 'REQ-0002' }),
    );

    expect(failure.title).toBe('The server does not answer');
    expect(failure.messages).toEqual(['no response', 'The request is REQ-0002 in the communication log.']);
  });

  it('lists what is wrong with the input and falls back for any other error', () => {
    const validation = describeError(
      new ApiError(400, { type: 'urn:testrunner:problem:validation', title: 'validation', status: 400, detail: 'x', problems: ['one', 'two'] }),
    );

    expect(validation.title).toBe('Validation');
    expect(validation.messages).toEqual(['one', 'two']);
    expect(describeError(new Error('boom')).messages).toEqual(['boom']);
  });
});
