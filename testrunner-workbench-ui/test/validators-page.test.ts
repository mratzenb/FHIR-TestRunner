import { afterEach, describe, expect, it, vi } from 'vitest';
import { revealed } from './editor-mock';
import type { ValidationView, ValidatorCheck, ValidatorView } from '../src/api/types';
import type { WbValidators } from '../src/ui/validators';
import { choose, fakeApi, find, findAll, flush, mount, textOf, tick, typeInto } from './helpers';

vi.mock('../src/ui/editor', async () => await import('./editor-mock'));
await import('../src/ui/validators');
await import('../src/ui/validation');

const managed: ValidatorView = { id: 'managed', name: 'Managed validator', mode: 'managed', igs: [], allowRemote: false, builtIn: true, problems: [] };
const attached: ValidatorView = {
  id: 'local-r4',
  name: 'Local R4',
  mode: 'attach',
  fhirVersion: 'R4',
  url: 'http://localhost:8082',
  igs: ['hl7.fhir.r4.core#4.0.1'],
  allowRemote: false,
  builtIn: false,
  problems: ['does not answer'],
};

function view(state: ValidationView['state'], extra: Partial<ValidationView> = {}): ValidationView {
  return { state, version: 'R4', igs: [], issues: [], warnings: [], ...extra };
}

describe('wb-validators', () => {
  afterEach(() => (document.body.innerHTML = ''));

  async function open(extra: Record<string, unknown> = {}, list: ValidatorView[] = [managed, attached]) {
    const methods = { listValidators: vi.fn().mockResolvedValue(list), ...extra };
    const element = mount<WbValidators>('wb-validators', { api: fakeApi(methods) });
    await flush(element);
    return { element, methods };
  }

  it('lists the managed validator, which cannot be changed, and the attached ones with their problems', async () => {
    const { element } = await open();

    const rows = findAll(element, 'tbody tr');
    expect(rows).toHaveLength(2);
    expect(textOf(rows[0] as HTMLElement)).toContain('managed – from the settings');
    expect(rows[0]?.querySelector('button.danger')).toBeNull();
    expect(textOf(rows[1] as HTMLElement)).toContain('Local R4');
    expect(textOf(rows[1] as HTMLElement)).toContain('http://localhost:8082');
    expect(textOf(rows[1] as HTMLElement)).toContain('hl7.fhir.r4.core#4.0.1');
    expect(textOf(rows[1] as HTMLElement)).toContain('does not answer');
    expect(rows[1]?.querySelector('button.danger')).not.toBeNull();
  });

  it('adds an attached validator from the form, with its IGs one per line', async () => {
    const createValidator = vi.fn().mockResolvedValue(attached);
    const { element } = await open({ createValidator });

    (find(element, 'button.primary') as HTMLButtonElement).click();
    await flush(element);
    const inputs = findAll<HTMLInputElement>(element, 'form input.wide');
    typeInto(inputs[0] as HTMLInputElement, 'Local R5');
    typeInto(find<HTMLInputElement>(element, 'form input.mono') as HTMLInputElement, ' http://localhost:8083 ');
    choose(find<HTMLSelectElement>(element, 'form select') as HTMLSelectElement, 'R5');
    typeInto(find<HTMLTextAreaElement>(element, 'form textarea') as HTMLTextAreaElement, 'hl7.fhir.r5.core#5.0.0\n\nmy.ig#1.0.0\n');
    await flush(element);
    const save = findAll<HTMLButtonElement>(element, 'form button').find((b) => b.textContent === 'Save') as HTMLButtonElement;
    save.click();
    await flush(element);

    expect(createValidator).toHaveBeenCalledExactlyOnceWith({
      id: '',
      name: 'Local R5',
      mode: 'attach',
      fhirVersion: 'R5',
      url: 'http://localhost:8083',
      igs: ['hl7.fhir.r5.core#5.0.0', 'my.ig#1.0.0'],
      allowRemote: false,
      note: undefined,
    });
    expect(find(element, 'form')).toBeUndefined();
  });

  it('warns, visibly, that what is validated is sent to a URL that may be another machine', async () => {
    const { element } = await open();
    (find(element, 'button.primary') as HTMLButtonElement).click();
    await flush(element);

    expect(find(element, '.remote-warning')).toBeUndefined();
    tick(find<HTMLInputElement>(element, 'input.allow-remote') as HTMLInputElement);
    await flush(element);

    expect(textOf(find(element, '.remote-warning') as HTMLElement)).toContain('What is validated is sent there');
  });

  it('shows what the server refused when the validator cannot be added', async () => {
    const problem = { type: 'urn:testrunner:problem:validation', title: 'v', status: 400, detail: 'x', problems: ['The URL names another machine'] };
    const { ApiError } = await import('../src/api/client');
    const { element } = await open({ createValidator: vi.fn().mockRejectedValue(new ApiError(400, problem)) });
    (find(element, 'button.primary') as HTMLButtonElement).click();
    await flush(element);

    (findAll<HTMLButtonElement>(element, 'form button').find((b) => b.textContent === 'Save') as HTMLButtonElement).click();
    await flush(element);

    expect(textOf(element)).toContain('The URL names another machine');
  });

  it('checks a validator and says READY when the valid TestScript is valid and the invalid one invalid', async () => {
    const check: ValidatorCheck = { id: 'local-r4', ready: true, problems: [], versions: [{ version: 'R4', valid: view('valid'), invalid: view('invalid'), ready: true }] };
    const checkValidator = vi.fn().mockResolvedValue(check);
    const { element } = await open({ checkValidator });

    (findAll<HTMLButtonElement>(element, 'tbody tr')[1]?.querySelector('button') as HTMLButtonElement).click();
    await flush(element);

    expect(checkValidator).toHaveBeenCalledExactlyOnceWith('local-r4');
    const readiness = find(element, '.readiness') as HTMLElement;
    expect(readiness.textContent).toBe('READY');
    expect(readiness.classList.contains('ok')).toBe(true);
    expect(textOf(find(element, '.version') as HTMLElement)).toContain('FHIR R4');
  });

  it('says NOT READY, and not to trust it, for a validator that calls the invalid TestScript valid', async () => {
    const check: ValidatorCheck = {
      id: 'local-r4',
      ready: false,
      problems: ['The invalid TestScript came back valid'],
      versions: [{ version: 'R4', valid: view('valid'), invalid: view('valid'), ready: false }],
    };
    const { element } = await open({ checkValidator: vi.fn().mockResolvedValue(check) });

    (findAll<HTMLButtonElement>(element, 'tbody tr')[1]?.querySelector('button') as HTMLButtonElement).click();
    await flush(element);

    const readiness = find(element, '.readiness') as HTMLElement;
    expect(readiness.textContent).toBe('NOT READY');
    expect(readiness.classList.contains('bad')).toBe(true);
    const text = textOf(find(element, 'section.control') as HTMLElement);
    expect(text).toContain('validates nothing – do not trust it');
    expect(text).toContain('The invalid TestScript came back valid');
  });

  it('is NOT READY when the API says ready but a state was not a validation', async () => {
    const check: ValidatorCheck = { id: 'managed', ready: true, problems: [], versions: [{ version: 'R4', valid: view('not-validated', { reason: 'unreachable' }), invalid: view('invalid'), ready: true }] };
    const { element } = await open({ checkValidator: vi.fn().mockResolvedValue(check) });

    (findAll<HTMLButtonElement>(element, 'tbody tr')[0]?.querySelector('button') as HTMLButtonElement).click();
    await flush(element);

    expect((find(element, '.readiness') as HTMLElement).textContent).toBe('NOT READY');
    expect(textOf(find(element, 'section.control') as HTMLElement)).toContain('not validated');
  });

  it('deletes an attached validator after a confirm, and not without it', async () => {
    const deleteValidator = vi.fn().mockResolvedValue(undefined);
    const confirm = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true);
    const { element, methods } = await open({ deleteValidator });
    const remove = () => (findAll<HTMLButtonElement>(element, 'tbody tr')[1]?.querySelector('button.danger') as HTMLButtonElement).click();

    remove();
    await flush(element);
    expect(deleteValidator).not.toHaveBeenCalled();
    remove();
    await flush(element);

    expect(deleteValidator).toHaveBeenCalledExactlyOnceWith('local-r4');
    expect(methods.listValidators).toHaveBeenCalledTimes(2);
    confirm.mockRestore();
  });
});

describe('wb-validation', () => {
  afterEach(() => (document.body.innerHTML = ''));

  it('shows not-validated as such, with the reason, and never as valid', async () => {
    const element = mount<HTMLElement & { view: ValidationView }>('wb-validation', { view: view('not-validated', { reason: 'no validator for R5' }) });
    await flush(element as never);

    const pill = find(element, '.pill') as HTMLElement;
    expect(pill.textContent).toBe('not validated');
    expect(pill.classList.contains('warn')).toBe(true);
    expect(pill.classList.contains('ok')).toBe(false);
    expect(textOf(element)).toContain('no validator for R5');
    expect(textOf(element)).not.toContain('No issues');
  });

  it('shows valid and invalid with the issues, and a line that can be gone to', async () => {
    const issues = [
      { severity: 'error' as const, message: 'Missing the status', expression: 'TestScript.status', line: 7, col: 3 },
      { severity: 'warning' as const, message: 'Consider a description' },
    ];
    const element = mount<HTMLElement & { view: ValidationView }>('wb-validation', { view: view('invalid', { issues, validator: 'local-r4', igs: ['my.ig#1'], warnings: ['slow'] }) });
    await flush(element as never);
    const wentTo: unknown[] = [];
    element.addEventListener('goto-line', (e) => wentTo.push((e as CustomEvent).detail));

    expect((find(element, '.pill') as HTMLElement).classList.contains('bad')).toBe(true);
    expect(textOf(element)).toContain('Missing the status');
    expect(textOf(element)).toContain('TestScript.status');
    expect(textOf(element)).toContain('validator local-r4');
    expect(textOf(element)).toContain('my.ig#1');
    const links = findAll<HTMLButtonElement>(element, 'button.link');
    expect(links).toHaveLength(1);
    expect(links[0]?.textContent).toBe('7:3');
    links[0]?.click();
    expect(wentTo).toEqual([{ line: 7, col: 3 }]);
    expect(revealed).toEqual([]);
  });

  it('puts what the validator said into the page as text, not as markup', async () => {
    const element = mount<HTMLElement & { view: ValidationView }>('wb-validation', {
      view: view('invalid', { issues: [{ severity: 'error', message: '<img src=x onerror=alert(1)>' }] }),
    });
    await flush(element as never);

    expect(find(element, 'img')).toBeUndefined();
    expect(textOf(element)).toContain('<img src=x onerror=alert(1)>');
  });
});
