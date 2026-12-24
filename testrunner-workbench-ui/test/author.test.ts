import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from '../src/api/client';
import type { ExchangeView, IgProfileView, SuiteView, ValidationView } from '../src/api/types';
import type { WbApp } from '../src/ui/app';
import type { WbAuthor } from '../src/ui/author';
import type { WbExchangeValidate } from '../src/ui/exchange-validate';
import { choose, fakeApi, find, findAll, flush, mount, textOf } from './helpers';

vi.mock('../src/ui/editor', async () => await import('./editor-mock'));
await import('../src/ui/author');
await import('../src/ui/exchange-validate');
await import('../src/ui/app');

const suites: SuiteView[] = [
  { name: 'AT-Core', path: 'suites/at-core', exists: true, writable: true, fhirVersion: 'R4', igs: ['at-core'], fhirServers: {} },
  { name: 'Other', path: 'suites/other', exists: true, writable: true, fhirVersion: 'R5', igs: [], fhirServers: {} },
  { name: 'Package', path: '/opt/suites/package', exists: true, writable: false, fhirVersion: 'R4', igs: [], fhirServers: {} },
];

function authorApi(extra: Record<string, unknown> = {}) {
  return fakeApi({
    listSuites: vi.fn().mockResolvedValue(suites),
    listTestScripts: vi.fn().mockResolvedValue([]),
    listFixtures: vi.fn().mockResolvedValue([]),
    listDrafts: vi.fn().mockResolvedValue([]),
    listGenerators: vi.fn().mockResolvedValue([]),
    getDraft: vi.fn().mockRejectedValue(new Error('unused')),
    ...extra,
  });
}

describe('wb-author', () => {
  beforeEach(() => {
    window.location.hash = '';
  });
  afterEach(() => {
    document.body.innerHTML = '';
    window.location.hash = '';
  });

  it('starts at the TestScripts of the first suite when the address names none', async () => {
    const api = authorApi();
    const element = mount<WbAuthor>('wb-author', { api });
    await flush(element);

    expect(find(element, 'wb-testscripts')).toBeDefined();
    expect(find<HTMLSelectElement>(element, 'select.suite')?.value).toBe('AT-Core');
    expect(api.listTestScripts).toHaveBeenCalledWith('AT-Core');
  });

  it('remembers the suite and the section in the address and shows them', async () => {
    window.location.hash = '#/author/Other/fixtures';
    const api = authorApi();
    const element = mount<WbAuthor>('wb-author', { api });
    await flush(element);

    expect(find(element, 'wb-fixtures')).toBeDefined();
    expect(find(element, 'wb-testscripts')).toBeUndefined();
    expect(api.listFixtures).toHaveBeenCalledWith('Other');
    const links = findAll<HTMLAnchorElement>(element, 'nav.sections a');
    expect(links.map((l) => l.getAttribute('href'))).toEqual(['#/author/Other/testscripts', '#/author/Other/fixtures', '#/author/Other/drafts', '#/author/Other/generate']);
    expect(links.map((l) => l.classList.contains('ok'))).toEqual([false, true, false, false]);
  });

  it('changes the address when the suite is chosen, and follows the address', async () => {
    window.location.hash = '#/author/AT-Core/drafts';
    const api = authorApi();
    const element = mount<WbAuthor>('wb-author', { api });
    await flush(element);

    choose(find<HTMLSelectElement>(element, 'select.suite') as HTMLSelectElement, 'Other');
    expect(window.location.hash).toBe('#/author/Other/drafts');
    window.dispatchEvent(new HashChangeEvent('hashchange'));
    await flush(element);

    expect(api.listDrafts).toHaveBeenCalled();
    expect(find<HTMLSelectElement>(element, 'select.suite')?.value).toBe('Other');
    expect(textOf(find(element, 'wb-drafts') as HTMLElement)).toContain('Drafts of Other');
  });

  it('opens the draft the address names', async () => {
    window.location.hash = '#/author/AT-Core/drafts/DRAFT-0003';
    const getDraft = vi.fn().mockRejectedValue(new ApiError(404, { type: 'urn:testrunner:problem:not-found', title: 'x', status: 404, detail: 'No draft DRAFT-0003' }));
    const element = mount<WbAuthor>('wb-author', { api: authorApi({ getDraft }) });
    await flush(element);

    expect(getDraft).toHaveBeenCalledWith('DRAFT-0003', false);
    expect(textOf(element)).toContain('No draft DRAFT-0003');
  });

  it('shows the generators in the Generate section', async () => {
    window.location.hash = '#/author/AT-Core/generate';
    const element = mount<WbAuthor>('wb-author', { api: authorApi() });
    await flush(element);

    expect(find(element, 'wb-generate')).toBeDefined();
    expect(textOf(element)).toContain('Generate for AT-Core');
  });

  it('points to the suites page when there is no suite', async () => {
    const element = mount<WbAuthor>('wb-author', { api: authorApi({ listSuites: vi.fn().mockResolvedValue([]) }) });
    await flush(element);

    expect(find<HTMLAnchorElement>(element, 'a')?.getAttribute('href')).toBe('#/suites');
  });

  it('says that a suite of the address does not exist', async () => {
    window.location.hash = '#/author/Nope/fixtures';
    const element = mount<WbAuthor>('wb-author', { api: authorApi() });
    await flush(element);

    expect(textOf(element)).toContain('Nope (no such suite)');
    expect(find(element, 'wb-fixtures')).toBeUndefined();
  });

  it('asks for the drafts of the suite only', async () => {
    window.location.hash = '#/author/Other/drafts';
    const api = authorApi();
    const element = mount<WbAuthor>('wb-author', { api });
    await flush(element);

    expect(api.listDrafts).toHaveBeenCalledWith('Other');
    expect(api.listDrafts).not.toHaveBeenCalledWith();
  });

  it('tells each section of a suite that is below the workspace that it can write', async () => {
    for (const section of ['testscripts', 'fixtures', 'drafts', 'generate']) {
      window.location.hash = `#/author/AT-Core/${section}`;
      const element = mount<WbAuthor>('wb-author', { api: authorApi() });
      await flush(element);

      expect(find(element, '.read-only-pill')).toBeUndefined();
      expect((find(element, `wb-${section}`) as HTMLElement & { writable: boolean }).writable).toBe(true);
      document.body.innerHTML = '';
    }
  });

  it('shows a suite outside the workspace as read only and tells each section so', async () => {
    for (const section of ['testscripts', 'fixtures', 'drafts', 'generate']) {
      window.location.hash = `#/author/Package/${section}`;
      const element = mount<WbAuthor>('wb-author', { api: authorApi() });
      await flush(element);

      const pill = find(element, '.read-only-pill') as HTMLElement;
      expect(pill.textContent).toBe('read only');
      expect(pill.getAttribute('title')).toContain('outside the workspace');
      expect((find(element, `wb-${section}`) as HTMLElement & { writable: boolean }).writable).toBe(false);
      document.body.innerHTML = '';
    }
  });
});

describe('wb-app', () => {
  afterEach(() => {
    document.body.innerHTML = '';
    window.location.hash = '';
  });

  it('has the pages Author, Runs and Validators in its navigation', async () => {
    window.location.hash = '#/validators';
    const app = mount<WbApp>('wb-app');
    await flush(app);

    const pills = findAll<HTMLAnchorElement>(app, 'nav a');
    expect(pills.map((p) => p.textContent)).toEqual(['Explore', 'Author', 'Runs', 'Validators', 'Servers', 'IGs', 'Suites']);
    expect(pills.map((p) => p.getAttribute('href'))).toContain('#/author');
    expect(pills.map((p) => p.getAttribute('href'))).toContain('#/runs');
    expect(find(app, 'wb-validators')).toBeDefined();
  });

  it('shows the runs page for #/runs and for the address of one run', async () => {
    window.location.hash = '#/runs/run_1';
    const app = mount<WbApp>('wb-app');
    await flush(app);

    expect(find(app, 'wb-runs')).toBeDefined();
    expect((find(app, 'wb-run-detail') as HTMLElement & { runId: string }).runId).toBe('run_1');
  });
});

describe('wb-exchange-validate', () => {
  afterEach(() => (document.body.innerHTML = ''));

  const exchange = { id: 'REQ-0003', request: { headers: [], body: { format: 'none', length: 0, text: true, truncated: false } }, response: { status: 200 } } as unknown as ExchangeView;
  const profiles: IgProfileView[] = [
    { url: 'http://x/StructureDefinition/AtPatient', name: 'AT Patient', file: 'a.json' },
    { url: 'http://x/StructureDefinition/AtObservation', file: 'b.json' },
  ];
  const view = (state: ValidationView['state'], change: Partial<ValidationView> = {}): ValidationView => ({ state, version: 'R4', igs: [], issues: [], warnings: [], ...change });

  async function open(extra: Record<string, unknown> = {}, value: ExchangeView = exchange) {
    const methods = { listSuites: vi.fn().mockResolvedValue(suites), listIgProfiles: vi.fn().mockResolvedValue(profiles), validateExchange: vi.fn().mockResolvedValue(view('valid')), ...extra };
    const element = mount<WbExchangeValidate>('wb-exchange-validate', { api: fakeApi(methods), exchange: value });
    await flush(element);
    return { element, methods };
  }

  it('validates the response against the base specification by default', async () => {
    const { element, methods } = await open();

    (find(element, 'button.validate') as HTMLButtonElement).click();
    await flush(element);

    expect(methods.validateExchange).toHaveBeenCalledExactlyOnceWith('REQ-0003', { target: 'response', suite: undefined, profile: undefined });
    expect(find(find(element, 'wb-validation') as HTMLElement, '.pill')?.textContent).toBe('valid');
  });

  it('fills the profiles from the IGs of the suite that was chosen, and validates against one of them', async () => {
    const { element, methods } = await open();

    choose(find<HTMLSelectElement>(element, 'select.suite') as HTMLSelectElement, 'AT-Core');
    await flush(element);
    expect(methods.listIgProfiles).toHaveBeenCalledExactlyOnceWith('at-core');
    const profile = find<HTMLSelectElement>(element, 'select.profile') as HTMLSelectElement;
    expect([...profile.options].map((o) => o.textContent?.trim())).toEqual(['the base specification', 'AT Patient', 'http://x/StructureDefinition/AtObservation']);
    choose(profile, 'http://x/StructureDefinition/AtPatient');
    await flush(element);
    (find(element, 'button.validate') as HTMLButtonElement).click();
    await flush(element);

    expect(methods.validateExchange).toHaveBeenCalledExactlyOnceWith('REQ-0003', { target: 'response', suite: 'AT-Core', profile: 'http://x/StructureDefinition/AtPatient' });
  });

  it('offers the request only when it has a body, and validates it when chosen', async () => {
    const withBody = { ...exchange, request: { headers: [], body: { format: 'json', length: 2, text: true, content: '{}', truncated: false } } } as unknown as ExchangeView;
    const { element, methods } = await open({}, withBody);
    const target = find<HTMLSelectElement>(element, 'select.target') as HTMLSelectElement;

    expect([...target.options].map((o) => o.disabled)).toEqual([false, false]);
    choose(target, 'request');
    await flush(element);
    (find(element, 'button.validate') as HTMLButtonElement).click();
    await flush(element);

    expect(methods.validateExchange).toHaveBeenCalledWith('REQ-0003', expect.objectContaining({ target: 'request' }));
  });

  it('disables the request when there is no body', async () => {
    const { element } = await open();

    expect([...(find<HTMLSelectElement>(element, 'select.target') as HTMLSelectElement).options].map((o) => o.disabled)).toEqual([false, true]);
  });

  it('shows a validation that could not be done as not validated, with the reason', async () => {
    const { element } = await open({ validateExchange: vi.fn().mockResolvedValue(view('not-validated', { reason: 'no validator that has the suite IGs' })) });

    (find(element, 'button.validate') as HTMLButtonElement).click();
    await flush(element);

    const pill = find(find(element, 'wb-validation') as HTMLElement, '.pill') as HTMLElement;
    expect(pill.textContent).toBe('not validated');
    expect(pill.classList.contains('ok')).toBe(false);
    expect(textOf(find(element, 'wb-validation') as HTMLElement)).toContain('no validator that has the suite IGs');
  });

  it('shows the issues with their line and what the workbench said when it fails', async () => {
    const issue = { severity: 'error' as const, message: 'Patient.gender: bad code', expression: 'Patient.gender', line: 3, col: 5 };
    const { element } = await open({ validateExchange: vi.fn().mockResolvedValue(view('invalid', { issues: [issue] })) });
    (find(element, 'button.validate') as HTMLButtonElement).click();
    await flush(element);
    expect(textOf(find(element, 'wb-validation') as HTMLElement)).toContain('Patient.gender: bad code');
    expect(find(element, 'button.link')?.textContent).toBe('3:5');

    const failing = await open({ validateExchange: vi.fn().mockRejectedValue(new ApiError(503, { type: 'urn:testrunner:problem:internal', title: 'x', status: 503, detail: 'The validator does not answer' })) });
    (find(failing.element, 'button.validate') as HTMLButtonElement).click();
    await flush(failing.element);
    expect(textOf(failing.element)).toContain('The validator does not answer');
  });
});
