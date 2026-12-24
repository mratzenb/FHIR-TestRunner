import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from '../src/api/client';
import type { ExchangeView, GenerationView, GeneratorView, OptionView, SuggestionView } from '../src/api/types';
import { defaultValues, type OptionValues } from '../src/lib/options';
import type { EventSourceLike } from '../src/lib/follow';
import type { WbGenerate } from '../src/ui/generate';
import type { WbGenerationRun } from '../src/ui/generation-run';
import type { WbOptionsForm } from '../src/ui/options-form';
import type { WbSuggestions } from '../src/ui/suggestions';
import { choose, fakeApi, find, findAll, flush, mount, textOf, tick, typeInto } from './helpers';

vi.mock('../src/ui/editor', async () => await import('./editor-mock'));
await import('../src/ui/generate');
await import('../src/ui/generation-run');
await import('../src/ui/options-form');
await import('../src/ui/suggestions');

const option = (change: Partial<OptionView> & Pick<OptionView, 'name' | 'type'>): OptionView => ({ label: `${change.name} label`, description: `${change.name} help`, allowedValues: [], required: false, ...change });

const options: OptionView[] = [
  option({ name: 'title', type: 'string', required: true }),
  option({ name: 'lines', type: 'text', defaultValue: 'one' }),
  option({ name: 'flag', type: 'boolean', defaultValue: 'true' }),
  option({ name: 'count', type: 'integer', defaultValue: '3' }),
  option({ name: 'mode', type: 'choice', allowedValues: ['auto', 'request', 'none'], defaultValue: 'auto' }),
];

function generator(change: Partial<GeneratorView> = {}): GeneratorView {
  return {
    id: 'external', label: 'External generator', description: 'Makes TestScripts from profiles', version: '2.1', accepts: ['profile', 'resource-type', 'exchange', 'capability-statement', 'server'],
    versions: ['R4', 'R5'], options, deterministic: false, local: true, enabled: true, builtIn: false, ...change,
  };
}

function generation(state: GenerationView['state'], change: Partial<GenerationView> = {}): GenerationView {
  return { id: 'GEN-1', generator: 'external', suite: 'AT', state, startedAt: 'now', progress: [], ...change };
}

describe('wb-options-form', () => {
  afterEach(() => (document.body.innerHTML = ''));

  async function form(values: OptionValues = defaultValues(options)) {
    const element = mount<WbOptionsForm>('wb-options-form', { options, values });
    await flush(element);
    return element;
  }

  it('draws a control for each of the five types, with the defaults filled in', async () => {
    const element = await form();

    const control = (name: string) => find(element, `[data-option="${name}"]`) as HTMLElement;
    expect((control('title').querySelector('input') as HTMLInputElement).type).toBe('text');
    expect((control('lines').querySelector('textarea') as HTMLTextAreaElement).value).toBe('one');
    const flag = control('flag').querySelector('input') as HTMLInputElement;
    expect([flag.type, flag.checked]).toEqual(['checkbox', true]);
    const count = control('count').querySelector('input') as HTMLInputElement;
    expect([count.type, count.value]).toEqual(['number', '3']);
    const mode = control('mode').querySelector('select') as HTMLSelectElement;
    expect([...mode.options].map((o) => o.value)).toEqual(['', 'auto', 'request', 'none']);
    expect(mode.value).toBe('auto');
  });

  it('marks what is required, says what each option is for and that a text takes a value per line', async () => {
    const element = await form();

    expect(textOf(find(element, '[data-option="title"]') as HTMLElement)).toContain('*');
    expect(textOf(find(element, '[data-option="count"]') as HTMLElement)).toContain('count help');
    expect(textOf(find(element, '[data-option="lines"]') as HTMLElement)).toContain('one value per line');
    expect(textOf(find(element, '[data-option="title"]') as HTMLElement)).toContain('Required.');
  });

  it('reports every change with all the values, as strings', async () => {
    const element = await form();
    const changes: OptionValues[] = [];
    element.addEventListener('values-change', (e) => {
      changes.push((e as CustomEvent<OptionValues>).detail);
      element.values = (e as CustomEvent<OptionValues>).detail;
    });
    const control = (name: string) => find(element, `[data-option="${name}"]`) as HTMLElement;

    typeInto(control('title').querySelector('input') as HTMLInputElement, 'My test');
    await flush(element);
    tick(control('flag').querySelector('input') as HTMLInputElement, false);
    await flush(element);
    typeInto(control('count').querySelector('input') as HTMLInputElement, '8');
    await flush(element);
    typeInto(control('lines').querySelector('textarea') as HTMLTextAreaElement, 'a\nb');
    await flush(element);
    choose(control('mode').querySelector('select') as HTMLSelectElement, 'none');

    expect(changes.map((c) => Object.keys(c).length)).toEqual([5, 5, 5, 5, 5]);
    expect(changes[0]).toMatchObject({ title: 'My test', flag: 'true' });
    expect(changes[1]).toMatchObject({ title: 'My test', flag: 'false' });
    expect(changes[2]).toMatchObject({ count: '8', flag: 'false' });
    expect(changes[3]).toMatchObject({ lines: 'a\nb', count: '8' });
    expect(changes[4]).toMatchObject({ mode: 'none', lines: 'a\nb' });
  });

  it('says that a generator without options has none', async () => {
    const element = mount<WbOptionsForm>('wb-options-form', { options: [], values: {} });
    await flush(element);

    expect(textOf(element)).toContain('no options');
  });
});

describe('wb-generate', () => {
  afterEach(() => (document.body.innerHTML = ''));

  async function open(generators: GeneratorView[], extra: Record<string, unknown> = {}) {
    const startGeneration = vi.fn().mockResolvedValue(generation('running'));
    const methods = { listGenerators: vi.fn().mockResolvedValue(generators), startGeneration, getGeneration: vi.fn().mockResolvedValue(generation('running')), ...extra };
    const element = mount<WbGenerate>('wb-generate', { api: fakeApi(methods), suite: 'AT', eventSource: undefined });
    await flush(element);
    return { element, startGeneration, methods };
  }

  it('shows what a generator says about itself: version, accepts, FHIR versions, deterministic, local', async () => {
    const { element } = await open([generator()]);

    const text = textOf(find(element, '.generator-info') as HTMLElement);
    expect(text).toContain('Makes TestScripts from profiles');
    expect(text).toContain('version 2.1');
    expect(text).toContain('may differ between runs – give a seed');
    expect(text).toContain('local only');
    expect(text).toContain('FHIR R4, R5');
    expect(findAll(element, '.accepts .pill').map((p) => p.textContent)).toEqual(['profile', 'resource-type', 'exchange', 'capability-statement', 'server']);
  });

  it('says why a generator that is off is off, and does not let it start', async () => {
    const { element } = await open([generator({ enabled: false, problem: 'off until it is turned on', id: 'llm', label: 'LLM' })]);

    expect(textOf(find(element, '.disabled-reason') as HTMLElement)).toContain('off until it is turned on');
    typeInto(find<HTMLInputElement>(element, 'input.target-reference') as HTMLInputElement, 'http://x/P');
    await flush(element);
    expect((find(element, 'button.start') as HTMLButtonElement).disabled).toBe(true);
  });

  it('draws a target form for each accepted kind', async () => {
    const { element } = await open([generator()]);
    const kind = find<HTMLSelectElement>(element, 'select.target-kind') as HTMLSelectElement;

    expect([...kind.options].map((o) => o.value)).toEqual(['profile', 'resource-type', 'capability-statement', 'server', 'exchange']);
    expect(find(element, 'input.target-reference')).toBeDefined();
    choose(kind, 'exchange');
    await flush(element);
    expect(find(element, 'textarea.target-exchanges')).toBeDefined();
    choose(kind, 'capability-statement');
    await flush(element);
    expect(find(element, 'textarea.target-text')).toBeDefined();
    expect(find(element, 'input.target-exchange')).toBeDefined();
  });

  async function capabilityForm() {
    const opened = await open([generator({ options: [] })]);
    choose(find<HTMLSelectElement>(opened.element, 'select.target-kind') as HTMLSelectElement, 'capability-statement');
    await flush(opened.element);
    return opened;
  }

  it('starts from the text of a CapabilityStatement – the text, never a URL to read it from', async () => {
    const { element, startGeneration } = await capabilityForm();
    const start = find<HTMLButtonElement>(element, 'button.start') as HTMLButtonElement;
    expect(start.disabled).toBe(true);
    expect(textOf(element)).toContain('Paste the CapabilityStatement, or give the id of the exchange');

    typeInto(find<HTMLTextAreaElement>(element, 'textarea.target-text') as HTMLTextAreaElement, ' {"resourceType":"CapabilityStatement"} ');
    await flush(element);
    start.click();
    await flush(element);

    expect(startGeneration.mock.calls[0]?.[0].target).toEqual({ kind: 'capability-statement', text: '{"resourceType":"CapabilityStatement"}', exchangeIds: [] });
  });

  it('starts from the one exchange of the explorer that read the CapabilityStatement', async () => {
    const { element, startGeneration } = await capabilityForm();

    typeInto(find<HTMLInputElement>(element, 'input.target-exchange') as HTMLInputElement, 'REQ-0004');
    await flush(element);
    (find(element, 'button.start') as HTMLButtonElement).click();
    await flush(element);

    expect(startGeneration.mock.calls[0]?.[0].target).toEqual({ kind: 'capability-statement', exchangeIds: ['REQ-0004'] });
  });

  it('starts any generator with the suite, version, seed, target and the values of its form', async () => {
    const { element, startGeneration } = await open([generator()]);
    const start = find<HTMLButtonElement>(element, 'button.start') as HTMLButtonElement;

    expect(start.disabled).toBe(true);
    typeInto(find<HTMLInputElement>(element, 'input.target-reference') as HTMLInputElement, ' http://x/StructureDefinition/P ');
    choose(find<HTMLSelectElement>(element, 'select.version') as HTMLSelectElement, 'R5');
    typeInto(find<HTMLInputElement>(element, 'input.seed') as HTMLInputElement, '42');
    typeInto(find<HTMLInputElement>(element, '[data-option="title"] input') as HTMLInputElement, 'My test');
    await flush(element);
    expect(start.disabled).toBe(false);
    start.click();
    await flush(element);

    expect(startGeneration).toHaveBeenCalledExactlyOnceWith({
      generator: 'external',
      suite: 'AT',
      version: 'R5',
      target: { kind: 'profile', reference: 'http://x/StructureDefinition/P', exchangeIds: [] },
      options: { title: 'My test', lines: 'one', flag: 'true', count: '3', mode: 'auto' },
      seed: 42,
    });
    expect(textOf(find(element, 'wb-generation-run') as HTMLElement)).toContain('GEN-1');
  });

  it('says that the generators make a draft only for a suite outside the workspace', async () => {
    const element = mount<WbGenerate>('wb-generate', { api: fakeApi({ listGenerators: vi.fn().mockResolvedValue([generator()]) }), suite: 'Package', writable: false, eventSource: undefined });
    await flush(element);

    expect(textOf(find(element, '.read-only') as HTMLElement)).toContain('outside the workspace');
    expect(textOf(find(element, '.read-only') as HTMLElement)).toContain('cannot be saved to this suite');
    typeInto(find<HTMLInputElement>(element, 'input.target-reference') as HTMLInputElement, 'http://x/P');
    typeInto(find<HTMLInputElement>(element, '[data-option="title"] input') as HTMLInputElement, 'T');
    await flush(element);
    expect((find(element, 'button.start') as HTMLButtonElement).disabled).toBe(false);
  });

  it('does not start with a required option empty or a seed that is not a number', async () => {
    const { element } = await open([generator()]);
    typeInto(find<HTMLInputElement>(element, 'input.target-reference') as HTMLInputElement, 'http://x/P');
    await flush(element);
    expect((find(element, 'button.start') as HTMLButtonElement).disabled).toBe(true);

    typeInto(find<HTMLInputElement>(element, '[data-option="title"] input') as HTMLInputElement, 'T');
    await flush(element);
    expect((find(element, 'button.start') as HTMLButtonElement).disabled).toBe(false);
    typeInto(find<HTMLInputElement>(element, 'input.seed') as HTMLInputElement, '1.5');
    await flush(element);
    expect((find(element, 'button.start') as HTMLButtonElement).disabled).toBe(true);
  });
});

describe('wb-generation-run', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => {
    vi.useRealTimers();
    document.body.innerHTML = '';
  });

  const request = { generator: 'exchange', suite: 'AT', target: { kind: 'exchange' as const, exchangeIds: ['REQ-1'] } };

  it('follows a generation by polling where there is no EventSource, and links to the draft when it has finished', async () => {
    const getGeneration = vi.fn().mockResolvedValueOnce(generation('running', { progress: ['Started'], fraction: 0.2 })).mockResolvedValue(generation('finished', { progress: ['Started', 'Done'], draftId: 'DRAFT-0007' }));
    const run = mount<WbGenerationRun>('wb-generation-run', { api: fakeApi({ startGeneration: vi.fn().mockResolvedValue(generation('running')), getGeneration }), suite: 'AT', eventSource: undefined });

    await run.start(request);
    await flush(run);
    expect(textOf(run)).toContain('Started');
    expect((find(run, '.pill') as HTMLElement).textContent).toBe('running');
    expect(find(run, 'button.cancel')).toBeDefined();
    expect(textOf(run)).toContain('following by polling');
    expect((find(run, 'progress') as HTMLProgressElement).value).toBe(0.2);

    await vi.advanceTimersByTimeAsync(500);
    await flush(run);

    expect((find(run, '.pill') as HTMLElement).textContent).toBe('finished');
    expect(find(run, 'button.cancel')).toBeUndefined();
    expect(find<HTMLAnchorElement>(run, 'a.draft-link')?.getAttribute('href')).toBe('#/author/AT/drafts/DRAFT-0007');
  });

  it('follows by the events of the stream when there is one', async () => {
    const sources: { emit(type: string, data: unknown): void }[] = [];
    const eventSource = (): EventSourceLike => {
      const listeners = new Map<string, (e: MessageEvent<string>) => void>();
      sources.push({ emit: (type, data) => listeners.get(type)?.({ data: JSON.stringify(data) } as MessageEvent<string>) });
      return { addEventListener: (type, l) => void listeners.set(type, l), close: vi.fn(), onerror: null };
    };
    const getGeneration = vi.fn().mockResolvedValue(generation('finished', { draftId: 'DRAFT-1' }));
    const run = mount<WbGenerationRun>('wb-generation-run', { api: fakeApi({ startGeneration: vi.fn().mockResolvedValue(generation('running')), getGeneration }), suite: 'AT', eventSource });

    await run.start(request);
    sources[0]?.emit('generation-progress', { sequence: 1, type: 'generation-progress', generation: 'GEN-1', message: 'Choosing the assertions', fraction: 0.4 });
    await flush(run);
    expect(textOf(run)).toContain('Choosing the assertions');
    expect(textOf(run)).not.toContain('following by polling');

    sources[0]?.emit('generation-finished', { sequence: 2, type: 'generation-finished', generation: 'GEN-1', message: 'Done', draftId: 'DRAFT-1' });
    await flush(run);
    expect(find(run, 'a.draft-link')).toBeDefined();
  });

  it('cancels a generation that is running', async () => {
    const cancelGeneration = vi.fn().mockResolvedValue(generation('cancelled'));
    const run = mount<WbGenerationRun>('wb-generation-run', {
      api: fakeApi({ startGeneration: vi.fn().mockResolvedValue(generation('running')), getGeneration: vi.fn().mockResolvedValue(generation('running')), cancelGeneration }),
      suite: 'AT',
      eventSource: undefined,
    });
    await run.start(request);
    await flush(run);

    (find(run, 'button.cancel') as HTMLButtonElement).click();
    await flush(run);

    expect(cancelGeneration).toHaveBeenCalledExactlyOnceWith('GEN-1');
    expect((find(run, '.pill') as HTMLElement).textContent).toBe('cancelled');
    expect(textOf(run)).toContain('nothing was made');
  });

  it('shows that another generation is running when the start is refused with a 409', async () => {
    const problem = { type: 'urn:testrunner:problem:generation-active', title: 'x', status: 409, detail: 'GEN-0 is running' };
    const run = mount<WbGenerationRun>('wb-generation-run', { api: fakeApi({ startGeneration: vi.fn().mockRejectedValue(new ApiError(409, problem)) }), suite: 'AT', eventSource: undefined });

    await run.start(request);
    await flush(run);

    expect(run.failure?.title).toBe('Another generation is running');
    expect(textOf(run)).toContain('Another generation is running');
    expect(find(run, 'button.cancel')).toBeUndefined();
  });

  it('shows how a generation failed', async () => {
    const run = mount<WbGenerationRun>('wb-generation-run', {
      api: fakeApi({ startGeneration: vi.fn().mockResolvedValue(generation('running')), getGeneration: vi.fn().mockResolvedValue(generation('failed', { error: 'The generator ran out of memory' })) }),
      suite: 'AT',
      eventSource: undefined,
    });

    await run.start(request);
    await flush(run);

    expect((find(run, '.pill') as HTMLElement).textContent).toBe('failed');
    expect(textOf(run)).toContain('The generator ran out of memory');
  });
});

describe('wb-suggestions', () => {
  afterEach(() => (document.body.innerHTML = ''));

  const exchange = { id: 'REQ-0007' } as ExchangeView;
  const suggestions: SuggestionView[] = [
    { id: 'status', label: 'The status is 200', kind: 'assertion', defaultOn: true, outcome: 'pass' },
    { id: 'contentType', label: 'The content type is application/fhir+json', kind: 'assertion', defaultOn: false, outcome: 'fail', message: 'it is text/plain' },
    { id: 'element:id', label: 'id is p1', kind: 'assertion', defaultOn: false, outcome: 'error', message: 'cannot be evaluated' },
    { id: 'variable', label: 'Keep the id in a variable', kind: 'variable', defaultOn: false },
  ];

  async function open() {
    const startGeneration = vi.fn().mockResolvedValue(generation('running', { id: 'GEN-9' }));
    const assertionSuggestions = vi.fn().mockResolvedValue(suggestions);
    const api = fakeApi({
      assertionSuggestions,
      listSuites: vi.fn().mockResolvedValue([
        { name: 'AT', path: 'AT', exists: true, writable: true, fhirVersion: 'R4', igs: [], fhirServers: {} },
        { name: 'Other', path: 'o', exists: true, writable: true, fhirVersion: 'R5', igs: [], fhirServers: {} },
        { name: 'Package', path: '/opt/p', exists: true, writable: false, fhirVersion: 'R4', igs: [], fhirServers: {} },
      ]),
      startGeneration,
      getGeneration: vi.fn().mockResolvedValue(generation('running', { id: 'GEN-9' })),
    });
    const element = mount<WbSuggestions>('wb-suggestions', { api, exchange, eventSource: undefined });
    await flush(element);
    return { element, startGeneration, assertionSuggestions };
  }

  it('asks for the suggestions of the exchange that is shown', async () => {
    const { assertionSuggestions } = await open();

    expect(assertionSuggestions).toHaveBeenCalledExactlyOnceWith('REQ-0007');
  });

  it('ticks only the status, and shows what the runner would decide about each', async () => {
    const { element } = await open();

    const items = findAll(element, 'li.suggestion');
    expect(items.map((i) => (i.querySelector('input') as HTMLInputElement).checked)).toEqual([true, false, false, false]);
    expect(items.map((i) => i.querySelector('.pill')?.textContent)).toEqual(['pass', 'fail', 'error', undefined]);
    expect(items[0]?.querySelector('.pill')?.classList.contains('ok')).toBe(true);
    expect(items[1]?.querySelector('.pill')?.classList.contains('bad')).toBe(true);
    expect(items[2]?.querySelector('.pill')?.classList.contains('warn')).toBe(true);
    expect(textOf(items[1] as HTMLElement)).toContain('it is text/plain');
    expect(textOf(items[3] as HTMLElement)).toContain('keeps the id in a variable');
  });

  it('starts the generation of the exchange generator with the ids that are ticked, one per line', async () => {
    const { element, startGeneration } = await open();
    const items = findAll(element, 'li.suggestion');

    tick(items[1]?.querySelector('input') as HTMLInputElement);
    tick(items[3]?.querySelector('input') as HTMLInputElement);
    typeInto(find<HTMLInputElement>(element, 'input.name') as HTMLInputElement, 'read-patient');
    choose(find<HTMLSelectElement>(element, 'select.fixture-source') as HTMLSelectElement, 'response');
    tick(find<HTMLInputElement>(element, 'input.drop-server-assigned') as HTMLInputElement, false);
    choose(find<HTMLSelectElement>(element, 'select.suite') as HTMLSelectElement, 'Other');
    await flush(element);
    (find(element, 'button.start') as HTMLButtonElement).click();
    await flush(element);

    expect(startGeneration).toHaveBeenCalledExactlyOnceWith({
      generator: 'exchange',
      suite: 'Other',
      target: { kind: 'exchange', exchangeIds: ['REQ-0007'] },
      options: { assertions: 'status\ncontentType\nvariable', fixtureSource: 'response', dropServerAssigned: 'false', name: 'read-patient' },
    });
    expect(textOf(find(element, 'wb-generation-run') as HTMLElement)).toContain('GEN-9');
  });

  it('says that a draft for a suite outside the workspace can be made but not saved to it, and still starts', async () => {
    const { element, startGeneration } = await open();
    expect(find(element, 'p.read-only')).toBeUndefined();

    choose(find<HTMLSelectElement>(element, 'select.suite') as HTMLSelectElement, 'Package');
    await flush(element);
    expect(textOf(find(element, 'p.read-only') as HTMLElement)).toContain('outside the workspace');
    expect(textOf(find(element, 'p.read-only') as HTMLElement)).toContain('not saved to it');
    (find(element, 'button.start') as HTMLButtonElement).click();
    await flush(element);

    expect(startGeneration).toHaveBeenCalledWith(expect.objectContaining({ suite: 'Package' }));
  });

  it('cannot start with nothing ticked', async () => {
    const { element } = await open();
    tick(findAll(element, 'li.suggestion')[0]?.querySelector('input') as HTMLInputElement, false);
    await flush(element);

    expect((find(element, 'button.start') as HTMLButtonElement).disabled).toBe(true);
    expect(textOf(element)).toContain('Tick at least one assertion');
  });
});
