import { describe, expect, it, vi } from 'vitest';
import { ApiClient, ApiError } from '../src/api/client';
import { describeError } from '../src/lib/problems';

interface Sent {
  url: string;
  method: string;
  body: unknown;
}

/** The client over a fetch that answers 200 with `{}` and remembers what it was asked. */
function recording(status = 200, answer: unknown = {}) {
  const sent: Sent[] = [];
  const fetchFn = vi.fn((url: string, init?: RequestInit) => {
    sent.push({ url, method: init?.method ?? 'GET', body: init?.body === undefined ? undefined : JSON.parse(init.body as string) });
    return Promise.resolve(new Response(status === 204 ? null : JSON.stringify(answer), { status, headers: { 'Content-Type': 'application/json' } }));
  });
  return { client: new ApiClient(fetchFn), sent };
}

const text = { text: 'x', replace: false };
const fixture = { name: 'Patient-p.json', text: '{}', replace: false, expectation: 'invalid' as const, reason: 'negative example' };

type Call = (client: ApiClient) => Promise<unknown>;

const cases: [string, Call, string, string, unknown?][] = [
  ['listValidators', (c) => c.listValidators(), 'GET', '/api/v1/validators'],
  ['createValidator', (c) => c.createValidator({ id: '', name: 'V', mode: 'attach', fhirVersion: 'R4', igs: [], allowRemote: false }), 'POST', '/api/v1/validators', { id: '', name: 'V', mode: 'attach', fhirVersion: 'R4', igs: [], allowRemote: false }],
  ['updateValidator', (c) => c.updateValidator('a b', { id: 'a b', name: 'V', mode: 'attach', fhirVersion: 'R5', igs: ['x'], allowRemote: true }), 'PUT', '/api/v1/validators/a%20b', { id: 'a b', name: 'V', mode: 'attach', fhirVersion: 'R5', igs: ['x'], allowRemote: true }],
  ['deleteValidator', (c) => c.deleteValidator('v1'), 'DELETE', '/api/v1/validators/v1'],
  ['checkValidator', (c) => c.checkValidator('v1'), 'POST', '/api/v1/validators/v1/check'],
  ['workspaceFile', (c) => c.workspaceFile('Test Scripts/a&b.json'), 'GET', '/api/v1/workspace/files?path=Test%20Scripts%2Fa%26b.json'],
  ['listTestScripts', (c) => c.listTestScripts('AT Core'), 'GET', '/api/v1/suites/AT%20Core/testscripts'],
  ['getTestScript', (c) => c.getTestScript('s', 'TestScript-a.json'), 'GET', '/api/v1/suites/s/testscripts/TestScript-a.json'],
  ['checkTestScript', (c) => c.checkTestScript('s', { text: 'x', file: 'TestScript-a.json' }), 'POST', '/api/v1/suites/s/testscripts/check', { text: 'x', file: 'TestScript-a.json' }],
  ['structureTestScript', (c) => c.structureTestScript('s', { text: 'x', edits: [] }), 'POST', '/api/v1/suites/s/testscripts/structure', { text: 'x', edits: [] }],
  ['getTestScriptSchema', (c) => c.getTestScriptSchema('R5'), 'GET', '/api/v1/testscript-schemas/R5'],
  ['validateTestScript', (c) => c.validateTestScript('s', { text: 'x', validatorId: 'v1' }), 'POST', '/api/v1/suites/s/testscripts/validate', { text: 'x', validatorId: 'v1' }],
  ['addTestScript', (c) => c.addTestScript('s', { name: 'TestScript-a.json', ...text }), 'POST', '/api/v1/suites/s/testscripts', { name: 'TestScript-a.json', ...text }],
  ['replaceTestScript', (c) => c.replaceTestScript('s', 'TestScript-a.json', { name: 'TestScript-a.json', ...text }), 'PUT', '/api/v1/suites/s/testscripts/TestScript-a.json', { name: 'TestScript-a.json', ...text }],
  ['deleteTestScript', (c) => c.deleteTestScript('s', 'TestScript-a.json'), 'DELETE', '/api/v1/suites/s/testscripts/TestScript-a.json'],
  ['listFixtures', (c) => c.listFixtures('s'), 'GET', '/api/v1/suites/s/fixtures'],
  ['getFixture', (c) => c.getFixture('s', 'Patient-p.json'), 'GET', '/api/v1/suites/s/fixtures/Patient-p.json'],
  ['checkFixture', (c) => c.checkFixture('s', { text: '{}', version: 'R4', expectation: 'valid' }), 'POST', '/api/v1/suites/s/fixtures/check', { text: '{}', version: 'R4', expectation: 'valid' }],
  ['addFixture', (c) => c.addFixture('s', fixture), 'POST', '/api/v1/suites/s/fixtures', fixture],
  ['replaceFixture', (c) => c.replaceFixture('s', 'Patient-p.json', fixture), 'PUT', '/api/v1/suites/s/fixtures/Patient-p.json', fixture],
  ['deleteFixture', (c) => c.deleteFixture('s', 'Patient-p.json'), 'DELETE', '/api/v1/suites/s/fixtures/Patient-p.json'],
  ['deleteFixture forced', (c) => c.deleteFixture('s', 'Patient-p.json', true), 'DELETE', '/api/v1/suites/s/fixtures/Patient-p.json?force=true'],
  ['setFixtureExpectation', (c) => c.setFixtureExpectation('s', 'Patient-p.json', { expectation: 'invalid', reason: 'r' }), 'PUT', '/api/v1/suites/s/fixtures/Patient-p.json/expectation', { expectation: 'invalid', reason: 'r' }],
  ['listGenerators', (c) => c.listGenerators(), 'GET', '/api/v1/generators'],
  ['listGenerations', (c) => c.listGenerations(), 'GET', '/api/v1/generations'],
  ['startGeneration', (c) => c.startGeneration({ generator: 'exchange', suite: 's', target: { kind: 'exchange', exchangeIds: ['REQ-1'] }, options: { assertions: 'status' } }), 'POST', '/api/v1/generations', { generator: 'exchange', suite: 's', target: { kind: 'exchange', exchangeIds: ['REQ-1'] }, options: { assertions: 'status' } }],
  ['getGeneration', (c) => c.getGeneration('GEN-1'), 'GET', '/api/v1/generations/GEN-1'],
  ['cancelGeneration', (c) => c.cancelGeneration('GEN-1'), 'POST', '/api/v1/generations/GEN-1/cancel'],
  ['listDrafts', (c) => c.listDrafts(), 'GET', '/api/v1/drafts'],
  ['listDrafts of a suite', (c) => c.listDrafts('AT Core'), 'GET', '/api/v1/drafts?suite=AT%20Core'],
  ['keepDraft', (c) => c.keepDraft({ suite: 's', artifacts: [{ kind: 'testscript', content: 'x' }] }), 'POST', '/api/v1/drafts', { suite: 's', artifacts: [{ kind: 'testscript', content: 'x' }] }],
  ['getDraft', (c) => c.getDraft('D-1'), 'GET', '/api/v1/drafts/D-1'],
  ['getDraft validated', (c) => c.getDraft('D-1', true), 'GET', '/api/v1/drafts/D-1?validate=true'],
  ['deleteDraft', (c) => c.deleteDraft('D-1'), 'DELETE', '/api/v1/drafts/D-1'],
  ['updateDraftArtifact', (c) => c.updateDraftArtifact('D-1', 'a/1', { name: 'n.json', content: 'c' }), 'PUT', '/api/v1/drafts/D-1/artifacts/a%2F1', { name: 'n.json', content: 'c' }],
  ['saveDraft', (c) => c.saveDraft('D-1', { replace: ['Patient-p.json'] }), 'POST', '/api/v1/drafts/D-1/save', { replace: ['Patient-p.json'] }],
  ['validateExchange', (c) => c.validateExchange('REQ-1', { target: 'request', suite: 's', profile: 'http://x/P' }), 'POST', '/api/v1/explore/exchanges/REQ-1/validate', { target: 'request', suite: 's', profile: 'http://x/P' }],
  ['assertionSuggestions', (c) => c.assertionSuggestions('REQ-1'), 'GET', '/api/v1/explore/exchanges/REQ-1/assertion-suggestions'],
  ['assertionSuggestions of a version', (c) => c.assertionSuggestions('REQ-1', 'R5'), 'GET', '/api/v1/explore/exchanges/REQ-1/assertion-suggestions?version=R5'],
];

describe('ApiClient of P2', () => {
  it.each(cases)('%s asks for the right URL with the right method and body', async (_name, call, method, url, body) => {
    const { client, sent } = recording(method === 'DELETE' ? 204 : 200);

    await call(client);

    expect(sent).toEqual([{ url, method, body }]);
  });

  it('returns what the workbench answered', async () => {
    const { client } = recording(200, [{ file: 'TestScript-a.json', state: 'ok' }]);

    await expect(client.listTestScripts('s')).resolves.toEqual([{ file: 'TestScript-a.json', state: 'ok' }]);
  });
});

function problem(status: number, kind: string, problems: string[]): ApiClient {
  const body = { type: `urn:testrunner:problem:${kind}`, title: kind, status, detail: problems.join('; '), problems };
  return new ApiClient(vi.fn().mockResolvedValue(new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/problem+json' } })));
}

describe('problems of P2', () => {
  it('lists every problem of a check-failed (422) and shows them all', async () => {
    const client = problem(422, 'check-failed', ['Test 1, action 2: no operation before the assertion', 'The fixture "p" is missing']);

    const error = (await client.addTestScript('s', { name: 'TestScript-a.json', ...text }).catch((e: unknown) => e)) as ApiError;

    expect(error).toBeInstanceOf(ApiError);
    expect(error.status).toBe(422);
    expect(error.kind).toBe('check-failed');
    expect(error.problems).toEqual(['Test 1, action 2: no operation before the assertion', 'The fixture "p" is missing']);
    expect(describeError(error)).toEqual({ kind: 'check-failed', title: 'Check failed', messages: error.problems });
  });

  it('names the users in a conflict (409) of a fixture that is used', async () => {
    const error = (await problem(409, 'conflict', ['TestScript-read.json uses it in test 1']).deleteFixture('s', 'Patient-p.json').catch((e: unknown) => e)) as ApiError;

    expect(error.status).toBe(409);
    expect(error.kind).toBe('conflict');
    expect(error.problems).toEqual(['TestScript-read.json uses it in test 1']);
  });

  it('says that another generation is running (409 generation-active)', async () => {
    const error = (await problem(409, 'generation-active', ['GEN-1 is running']).startGeneration({ generator: 'g', suite: 's', target: { kind: 'profile', exchangeIds: [] } }).catch((e: unknown) => e)) as ApiError;

    expect(error.kind).toBe('generation-active');
    expect(describeError(error).title).toBe('Another generation is running');
    expect(describeError(error).messages).toContain('GEN-1 is running');
  });

  it('knows a path outside the workspace (400) by its kind', async () => {
    const error = (await problem(400, 'path-outside-workspace', ['The suite is outside the workspace']).addFixture('s', fixture).catch((e: unknown) => e)) as ApiError;

    expect(error.kind).toBe('path-outside-workspace');
  });
});
