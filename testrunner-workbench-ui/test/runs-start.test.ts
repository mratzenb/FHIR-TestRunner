import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from '../src/api/client';
import type { RunView, ServerProfile, SuiteView } from '../src/api/types';
import type { WbRunStart } from '../src/ui/run-start';
import { choose, deferred, fakeApi, find, findAll, flush, mount, textOf, tick, typeInto } from './helpers';
import { HOSTILE, RUN, listed, planned, preview, runView } from './run-samples';

await import('../src/ui/run-start');

const suites: SuiteView[] = [
  { name: 'AT', path: 'suites/at', exists: true, writable: true, fhirVersion: 'R4', igs: [], server: 'local', fhirServers: {} },
  { name: 'Other', path: 'suites/other', exists: true, writable: true, fhirVersion: 'R5', igs: [], fhirServers: {} },
];

const servers: ServerProfile[] = [
  { id: 'local', name: 'Local HAPI', baseUrl: 'http://localhost:8080/fhir', headers: {} },
  { id: 'prod', name: 'Production', baseUrl: 'https://fhir.example.org/r4', headers: {} },
];

async function open(methods: Record<string, unknown> = {}, props: Partial<WbRunStart> = {}) {
  const previewRun = vi.fn().mockResolvedValue(preview());
  const startRun = vi.fn().mockResolvedValue(runView('running'));
  const element = mount<WbRunStart>('wb-run-start', { api: fakeApi({ previewRun, startRun, ...methods }), suites, servers, ...props });
  await flush(element);
  return { element, previewRun: (methods['previewRun'] ?? previewRun) as ReturnType<typeof vi.fn>, startRun: (methods['startRun'] ?? startRun) as ReturnType<typeof vi.fn> };
}

const suiteBox = (element: WbRunStart, name: string) => findAll<HTMLInputElement>(element, 'input.run-suite').find((box) => box.value === name) as HTMLInputElement;
const click = (element: WbRunStart, selector: string) => (find(element, selector) as HTMLButtonElement).click();
const panel = (element: WbRunStart) => find(element, 'div.preview') as HTMLElement;
const injected = (element: WbRunStart) => findAll(element, 'img, script, iframe');

describe('wb-run-start: the form', () => {
  afterEach(() => (document.body.innerHTML = ''));

  it('has a checkbox for each suite, labelled with its name, all unchecked when there are several', async () => {
    const { element } = await open();

    const boxes = findAll<HTMLInputElement>(element, 'input.run-suite');
    expect(boxes.map((b) => b.value)).toEqual(['AT', 'Other']);
    expect(boxes.map((b) => b.closest('label')?.textContent?.trim())).toEqual(['AT', 'Other']);
    expect(boxes.map((b) => b.checked)).toEqual([false, false]);
  });

  it('checks the one suite there is', async () => {
    const { element } = await open({}, { suites: [suites[0] as SuiteView] });

    expect(findAll<HTMLInputElement>(element, 'input.run-suite').map((b) => b.checked)).toEqual([true]);
  });

  it('checks the one suite once the suites have loaded, unless the person has chosen already', async () => {
    const { element } = await open({}, { suites: [] });
    expect(findAll(element, 'input.run-suite')).toHaveLength(0);
    expect(textOf(element)).toContain('There is no suite yet');

    element.suites = [suites[0] as SuiteView];
    await flush(element);
    expect(suiteBox(element, 'AT').checked).toBe(true);

    tick(suiteBox(element, 'AT'), false);
    element.suites = [{ ...(suites[0] as SuiteView) }];
    await flush(element);
    expect(suiteBox(element, 'AT').checked).toBe(false);
  });

  it('offers each suite´s own server first, then every server by id with its name', async () => {
    const { element } = await open();

    const select = find<HTMLSelectElement>(element, 'select.run-server') as HTMLSelectElement;
    expect([...select.options].map((o) => [o.value, o.textContent?.trim()])).toEqual([
      ['', "each suite's own server"],
      ['local', 'Local HAPI'],
      ['prod', 'Production'],
    ]);
    expect(select.value).toBe('');
  });

  it('offers the modes run and check, and says that a check sends nothing', async () => {
    const { element } = await open();

    const mode = find<HTMLSelectElement>(element, 'select.run-mode') as HTMLSelectElement;
    expect([...mode.options].map((o) => o.value)).toEqual(['run', 'check']);
    expect(textOf(element)).toContain('A check loads and checks the TestScripts and sends nothing');
  });

  it('has the fields of the selection and the limits', async () => {
    const { element } = await open();

    expect(find<HTMLInputElement>(element, 'input.run-testscripts')?.placeholder).toMatch(/file name, name or url/);
    expect(find<HTMLInputElement>(element, 'input.run-tests')?.placeholder).toMatch(/test names/);
    for (const [selector, type] of [['input.run-parallelism', 'number'], ['input.run-timeout', 'number'], ['input.run-testscript-timeout', 'number'], ['input.run-failfast', 'checkbox']]) {
      expect(find<HTMLInputElement>(element, selector as string)?.type).toBe(type);
    }
    const validate = find<HTMLSelectElement>(element, 'select.run-validate') as HTMLSelectElement;
    expect([...validate.options].map((o) => o.value)).toEqual(['', 'true', 'false']);
  });

  it('does not submit when Enter is pressed in a field', async () => {
    const { element, startRun } = await open();
    const form = find<HTMLFormElement>(element, 'form') as HTMLFormElement;

    const prevented = !form.dispatchEvent(new Event('submit', { cancelable: true }));

    expect(prevented).toBe(true);
    expect(startRun).not.toHaveBeenCalled();
  });
});

describe('wb-run-start: the preview', () => {
  afterEach(() => (document.body.innerHTML = ''));

  it('asks the workbench what the form would do, with the form as the request', async () => {
    const { element, previewRun } = await open();
    tick(suiteBox(element, 'AT'));
    tick(suiteBox(element, 'Other'));
    choose(find<HTMLSelectElement>(element, 'select.run-server') as HTMLSelectElement, 'prod');
    choose(find<HTMLSelectElement>(element, 'select.run-mode') as HTMLSelectElement, 'check');
    typeInto(find<HTMLInputElement>(element, 'input.run-testscripts') as HTMLInputElement, 'Patient-*.json, Obs*');
    typeInto(find<HTMLInputElement>(element, 'input.run-tests') as HTMLInputElement, 'read*');
    typeInto(find<HTMLInputElement>(element, 'input.run-parallelism') as HTMLInputElement, '3');
    typeInto(find<HTMLInputElement>(element, 'input.run-timeout') as HTMLInputElement, '600');
    typeInto(find<HTMLInputElement>(element, 'input.run-testscript-timeout') as HTMLInputElement, '30');
    tick(find<HTMLInputElement>(element, 'input.run-failfast') as HTMLInputElement);
    choose(find<HTMLSelectElement>(element, 'select.run-validate') as HTMLSelectElement, 'false');
    await flush(element);

    click(element, 'button.preview');
    await flush(element);

    expect(previewRun).toHaveBeenCalledExactlyOnceWith({
      suites: ['AT', 'Other'],
      server: 'prod',
      mode: 'check',
      testScripts: ['Patient-*.json', 'Obs*'],
      tests: ['read*'],
      options: { parallelism: 3, timeoutSeconds: 600, testScriptTimeoutSeconds: 30, failFast: true, validateTestScripts: false },
      secrets: {},
    });
  });

  it('shows the problems as bad, the warnings, the suites with server, IGs and validator cost, and the TestScripts it would run', async () => {
    const previewRun = vi.fn().mockResolvedValue(
      preview({
        ready: false,
        problems: ['The IG at-core of the suite AT cannot be resolved', 'The suite Other has no server'],
        warnings: ['The server local is FHIR R5, the suite AT is FHIR R4'],
        suites: [
          planned({ destinations: [{ index: 1, server: 'local', serverUrl: 'http://localhost:8080/fhir' }, { index: 2, server: 'other', serverUrl: 'http://localhost:8082/fhir' }] }),
          planned({ name: 'Other', server: undefined, serverUrl: undefined, igs: [], validatorCost: undefined }),
        ],
        testScripts: [listed(0, { tests: ['read', 'search'], testCount: 2, destinations: [1, 2] }), listed(1, { name: undefined, problem: 'The file is not a TestScript', tests: [], testCount: 0 })],
      }),
    );
    const { element } = await open({ previewRun });
    tick(suiteBox(element, 'AT'));

    click(element, 'button.preview');
    await flush(element);

    const problems = findAll(panel(element), 'ul.problems li');
    expect(problems.map((li) => li.textContent)).toEqual(['The IG at-core of the suite AT cannot be resolved', 'The suite Other has no server']);
    expect(problems.every((li) => li.classList.contains('bad'))).toBe(true);
    expect(findAll(panel(element), 'ul.warnings li').map((li) => li.textContent)).toEqual(['The server local is FHIR R5, the suite AT is FHIR R4']);

    const planned0 = findAll(panel(element), '.suites li');
    expect(planned0).toHaveLength(2);
    expect(textOf(planned0[0] as HTMLElement)).toContain('AT');
    expect(textOf(planned0[0] as HTMLElement)).toContain('http://localhost:8080/fhir');
    expect(textOf(planned0[0] as HTMLElement)).toContain('hl7.fhir.at.core#2.0.0');
    expect(textOf(planned0[0] as HTMLElement)).toContain('about 40 s for the first validation');
    expect(textOf(planned0[0] as HTMLElement)).toContain('Destinations: 1 → local http://localhost:8080/fhir, 2 → other http://localhost:8082/fhir');
    expect(textOf(planned0[1] as HTMLElement)).not.toContain('Destinations');
    expect(textOf(planned0[1] as HTMLElement)).toContain('no server');

    const listedItems = findAll(panel(element), 'ol.listed li');
    expect(listedItems).toHaveLength(2);
    expect(textOf(listedItems[0] as HTMLElement)).toContain('TestScript-0.json');
    expect(textOf(listedItems[0] as HTMLElement)).toContain('Script 0');
    expect(textOf(listedItems[0] as HTMLElement)).toContain('read, search');
    expect(textOf(listedItems[0] as HTMLElement)).toContain('servers 1, 2');
    expect(textOf(listedItems[1] as HTMLElement)).not.toContain('servers');
    expect(listedItems[0]?.classList.contains('bad')).toBe(false);
    expect(listedItems[1]?.classList.contains('bad')).toBe(true);
    expect(textOf(listedItems[1] as HTMLElement)).toContain('The file is not a TestScript');
  });

  it('shows the configuration the run would write, in a details element, as text', async () => {
    const config = `testrunner:\n  suites:\n    - name: AT\n      note: ${HOSTILE}\n`;
    const { element } = await open({ previewRun: vi.fn().mockResolvedValue(preview({ effectiveConfig: config })) });

    click(element, 'button.preview');
    await flush(element);

    const details = find(panel(element), 'details.effective-config') as HTMLDetailsElement;
    expect(details.querySelector('summary')?.textContent).toBe('Configuration this run would write');
    expect(details.querySelector('pre')?.textContent).toBe(config);
    expect(injected(element)).toHaveLength(0);
  });

  it('says that nothing keeps it from starting when it is ready', async () => {
    const { element } = await open();

    click(element, 'button.preview');
    await flush(element);

    expect(textOf(find(panel(element), '.ready') as HTMLElement)).toContain('Nothing keeps this run from starting');
    expect(findAll(panel(element), 'ul.problems')).toHaveLength(0);
  });

  it('does not show a preview before it was asked for', async () => {
    const { element } = await open();

    expect(find(element, 'div.preview')).toBeUndefined();
  });

  it('shows text as text: a problem, a warning, a name, a file and a validator cost that look like markup', async () => {
    const previewRun = vi.fn().mockResolvedValue(
      preview({
        ready: false,
        problems: [HOSTILE],
        warnings: [HOSTILE],
        suites: [planned({ name: HOSTILE, validatorCost: HOSTILE, igs: [HOSTILE] })],
        testScripts: [listed(0, { file: HOSTILE, name: HOSTILE, tests: [HOSTILE], problem: HOSTILE })],
      }),
    );
    const { element } = await open({ previewRun });

    click(element, 'button.preview');
    await flush(element);

    expect(injected(element)).toHaveLength(0);
    expect(textOf(panel(element))).toContain(HOSTILE);
    expect(findAll(panel(element), 'ul.problems li')[0]?.textContent).toBe(HOSTILE);
  });

  it('shows a preview that failed, and keeps the previous one out of the way', async () => {
    const problem = { type: 'urn:testrunner:problem:validation', title: 'Validation', status: 400, detail: 'x', problems: ['The request is no run'] };
    const { element } = await open({ previewRun: vi.fn().mockRejectedValue(new ApiError(400, problem)) });

    click(element, 'button.preview');
    await flush(element);

    expect(textOf(find(element, 'wb-problem') as HTMLElement)).toContain('The request is no run');
    expect(find(element, 'div.preview')).toBeUndefined();
  });

  it('keeps Start enabled while the preview says it is not ready: the workbench checks again', async () => {
    const { element } = await open({ previewRun: vi.fn().mockResolvedValue(preview({ ready: false, problems: ['not yet'] })) });

    click(element, 'button.preview');
    await flush(element);

    expect((find(element, 'button.start') as HTMLButtonElement).disabled).toBe(false);
    expect(findAll(panel(element), 'ul.problems li')).toHaveLength(1);
  });

  it('says when the form has changed since the preview, until it is previewed again', async () => {
    const { element } = await open();
    click(element, 'button.preview');
    await flush(element);
    expect(find(element, '.stale')).toBeUndefined();

    typeInto(find<HTMLInputElement>(element, 'input.run-tests') as HTMLInputElement, 'read*');
    await flush(element);
    expect(textOf(find(element, '.stale') as HTMLElement)).toContain('preview again');

    click(element, 'button.preview');
    await flush(element);
    expect(find(element, '.stale')).toBeUndefined();
  });
});

describe('wb-run-start: environment variables that are not set', () => {
  afterEach(() => (document.body.innerHTML = ''));

  const missing = () => preview({ ready: false, problems: ['The environment variables API_TOKEN, CLIENT_SECRET are not set'], missingEnvironment: ['API_TOKEN', 'CLIENT_SECRET'] });

  async function previewed(startRun = vi.fn().mockResolvedValue(runView('running')), previewRun = vi.fn().mockResolvedValue(missing())) {
    const { element } = await open({ previewRun, startRun });
    tick(suiteBox(element, 'AT'));
    click(element, 'button.preview');
    await flush(element);
    return { element, startRun, previewRun };
  }

  const secret = (element: WbRunStart, name: string) => find<HTMLInputElement>(element, `input.secret[data-name="${name}"]`) as HTMLInputElement;

  it('asks for each of them: a password input labelled with the name, and says what happens to the value', async () => {
    const { element } = await previewed();

    const note = find(element, '.missing') as HTMLElement;
    expect(textOf(note)).toContain('for this run only');
    expect(textOf(note)).toContain('kept in memory, never written');
    const inputs = findAll<HTMLInputElement>(element, 'input.secret');
    expect(inputs.map((i) => i.getAttribute('data-name'))).toEqual(['API_TOKEN', 'CLIENT_SECRET']);
    expect(inputs.every((i) => i.type === 'password')).toBe(true);
    expect(inputs.map((i) => i.closest('label')?.textContent?.trim())).toEqual(['API_TOKEN', 'CLIENT_SECRET']);
  });

  it('does not ask when nothing is missing', async () => {
    const { element } = await open();

    click(element, 'button.preview');
    await flush(element);

    expect(find(element, '.missing')).toBeUndefined();
    expect(find(element, 'input.secret')).toBeUndefined();
  });

  it('sends the typed values in secrets of the start, for the names that were given a value only', async () => {
    const { element, startRun } = await previewed();
    typeInto(secret(element, 'API_TOKEN'), 's3cr3t-value');
    await flush(element);

    click(element, 'button.start');
    await flush(element);

    expect(startRun).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ suites: ['AT'], secrets: { API_TOKEN: 's3cr3t-value' } }));
  });

  it('sends no secrets when none was typed', async () => {
    const { element, startRun } = await previewed();

    click(element, 'button.start');
    await flush(element);

    expect(startRun.mock.calls[0]?.[0]).toMatchObject({ secrets: {} });
  });

  it('clears the values, the inputs and the preview once the run has started, and never shows a value', async () => {
    const { element, startRun } = await previewed();
    typeInto(secret(element, 'API_TOKEN'), 's3cr3t-value');
    typeInto(secret(element, 'CLIENT_SECRET'), 'other-value');
    await flush(element);
    expect(textOf(element)).not.toContain('s3cr3t-value');

    click(element, 'button.start');
    await flush(element);

    expect(startRun).toHaveBeenCalledTimes(1);
    expect(element.secrets).toEqual({});
    expect(element.missing).toEqual([]);
    expect(findAll(element, 'input.secret')).toHaveLength(0);
    expect(find(element, 'div.preview')).toBeUndefined();
    expect(element.shadowRoot?.innerHTML).not.toContain('s3cr3t-value');
    expect(window.location.href).not.toContain('s3cr3t-value');

    click(element, 'button.preview');
    await flush(element);
    expect(secret(element, 'API_TOKEN').value).toBe('');
    expect(startRun).toHaveBeenCalledTimes(1);
  });

  it('keeps what was typed when the start is refused, so that it can be started again', async () => {
    const problem = { type: 'urn:testrunner:problem:run-active', title: 'A run is active', status: 409, detail: 'run_1 is running' };
    const startRun = vi.fn().mockRejectedValueOnce(new ApiError(409, problem)).mockResolvedValue(runView('running'));
    const { element } = await previewed(startRun);
    typeInto(secret(element, 'API_TOKEN'), 's3cr3t-value');
    await flush(element);

    click(element, 'button.start');
    await flush(element);
    expect(secret(element, 'API_TOKEN').value).toBe('s3cr3t-value');

    click(element, 'button.start');
    await flush(element);
    expect(startRun).toHaveBeenCalledTimes(2);
    expect(startRun.mock.calls[1]?.[0]).toMatchObject({ secrets: { API_TOKEN: 's3cr3t-value' } });
    expect(element.secrets).toEqual({});
  });

  it('previews with the values typed so far, and keeps asking for a variable that has a value, though it is no longer missing', async () => {
    const previewRun = vi.fn().mockResolvedValueOnce(missing()).mockResolvedValue(preview({ ready: true }));
    const { element } = await previewed(undefined, previewRun);
    typeInto(secret(element, 'API_TOKEN'), 's3cr3t-value');
    await flush(element);

    click(element, 'button.preview');
    await flush(element);

    expect(previewRun.mock.calls[1]?.[0]).toMatchObject({ secrets: { API_TOKEN: 's3cr3t-value' } });
    // the one without a value is no longer asked for, the one with a value stays and keeps it
    expect(findAll(element, 'input.secret').map((i) => i.getAttribute('data-name'))).toEqual(['API_TOKEN']);
    expect(secret(element, 'API_TOKEN').value).toBe('s3cr3t-value');
  });

  it('keeps the inputs while the form has changed since the preview', async () => {
    const { element } = await previewed();
    typeInto(secret(element, 'API_TOKEN'), 'abc');

    typeInto(find<HTMLInputElement>(element, 'input.run-tests') as HTMLInputElement, 'read*');
    await flush(element);

    expect(secret(element, 'API_TOKEN').value).toBe('abc');
  });
});

describe('wb-run-start: starting', () => {
  afterEach(() => (document.body.innerHTML = ''));

  it('posts the form as it is, with what is empty left out', async () => {
    const { element, startRun } = await open();
    tick(suiteBox(element, 'AT'));

    click(element, 'button.start');
    await flush(element);

    expect(startRun).toHaveBeenCalledExactlyOnceWith({ suites: ['AT'], mode: 'run', testScripts: [], tests: [], options: {}, secrets: {} });
  });

  it('posts the suites in the order they were chosen in, and the server and mode', async () => {
    const { element, startRun } = await open();
    tick(suiteBox(element, 'Other'));
    tick(suiteBox(element, 'AT'));
    choose(find<HTMLSelectElement>(element, 'select.run-server') as HTMLSelectElement, 'local');
    choose(find<HTMLSelectElement>(element, 'select.run-mode') as HTMLSelectElement, 'check');
    typeInto(find<HTMLInputElement>(element, 'input.run-parallelism') as HTMLInputElement, '2');
    await flush(element);

    click(element, 'button.start');
    await flush(element);

    expect(startRun).toHaveBeenCalledExactlyOnceWith({ suites: ['Other', 'AT'], server: 'local', mode: 'check', testScripts: [], tests: [], options: { parallelism: 2 }, secrets: {} });
  });

  it('tells the page which run it started, with the run', async () => {
    const started: RunView[] = [];
    const { element } = await open({ startRun: vi.fn().mockResolvedValue(runView('running', { id: 'run_77' })) });
    element.addEventListener('run-started', (e) => started.push((e as CustomEvent<RunView>).detail));
    tick(suiteBox(element, 'AT'));

    click(element, 'button.start');
    await flush(element);

    expect(started.map((s) => [s.id, s.state])).toEqual([['run_77', 'running']]);
  });

  it('is off while the request is in flight, with the reason as text, and on again after', async () => {
    const answer = deferred<RunView>();
    const { element, startRun } = await open({ startRun: vi.fn().mockReturnValue(answer.promise) });
    tick(suiteBox(element, 'AT'));

    click(element, 'button.start');
    await flush(element);
    const start = find<HTMLButtonElement>(element, 'button.start') as HTMLButtonElement;
    expect(start.disabled).toBe(true);
    expect(textOf(find(element, '.start-why') as HTMLElement)).toContain('Starting the run');
    start.click();
    expect(startRun).toHaveBeenCalledTimes(1);

    answer.resolve(runView('running'));
    await flush(element);
    expect((find(element, 'button.start') as HTMLButtonElement).disabled).toBe(false);
    expect(find(element, '.start-why')).toBeUndefined();
  });

  it('is off while a run of the page is on its way, and says which', async () => {
    const { element, startRun } = await open({}, { runningId: RUN });

    const start = find<HTMLButtonElement>(element, 'button.start') as HTMLButtonElement;
    expect(start.disabled).toBe(true);
    expect(textOf(find(element, '.start-why') as HTMLElement)).toContain(`Run ${RUN} is running`);
    expect(textOf(find(element, '.start-why') as HTMLElement)).toContain('One run runs at a time');
    expect((find(element, 'button.preview') as HTMLButtonElement).disabled).toBe(false);
    start.click();
    expect(startRun).not.toHaveBeenCalled();

    element.runningId = undefined;
    await flush(element);
    expect((find(element, 'button.start') as HTMLButtonElement).disabled).toBe(false);
  });

  it('shows run-active (409) with the workbench´s words, and leaves Start on', async () => {
    const problem = { type: 'urn:testrunner:problem:run-active', title: 'A run is active', status: 409, detail: 'run_20261223_090000 is running' };
    const { element } = await open({ startRun: vi.fn().mockRejectedValue(new ApiError(409, problem)) });
    tick(suiteBox(element, 'AT'));

    click(element, 'button.start');
    await flush(element);

    const shown = textOf(find(element, 'wb-problem') as HTMLElement);
    expect(shown).toContain('Another run is running');
    expect(shown).toContain('run_20261223_090000 is running');
    expect((find(element, 'button.start') as HTMLButtonElement).disabled).toBe(false);
  });

  it('shows a validation problem with every problem in it, and does not announce a run', async () => {
    const problem = { type: 'urn:testrunner:problem:validation', title: 'Validation', status: 400, detail: 'x', problems: ['Choose at least one suite to run', 'The suite Other has no server'] };
    const started = vi.fn();
    const { element } = await open({ startRun: vi.fn().mockRejectedValue(new ApiError(400, problem)) });
    element.addEventListener('run-started', started);

    click(element, 'button.start');
    await flush(element);

    const shown = findAll(find(element, 'wb-problem') as HTMLElement, 'li').map((li) => li.textContent);
    expect(shown).toEqual(['Choose at least one suite to run', 'The suite Other has no server']);
    expect(started).not.toHaveBeenCalled();
  });

  it('clears the failure when the form is started again', async () => {
    const problem = { type: 'urn:testrunner:problem:run-active', title: 'x', status: 409, detail: 'busy' };
    const startRun = vi.fn().mockRejectedValueOnce(new ApiError(409, problem)).mockResolvedValue(runView('running'));
    const { element } = await open({ startRun });

    click(element, 'button.start');
    await flush(element);
    expect(textOf(find(element, 'wb-problem') as HTMLElement)).toContain('busy');
    click(element, 'button.start');
    await flush(element);

    expect(textOf(find(element, 'wb-problem') as HTMLElement)).not.toContain('busy');
  });
});
