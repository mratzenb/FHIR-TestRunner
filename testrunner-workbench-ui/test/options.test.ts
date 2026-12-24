import { describe, expect, it } from 'vitest';
import type { GeneratorView, OptionView } from '../src/api/types';
import { collectValues, defaultValues, optionProblems } from '../src/lib/options';
import { acceptedKinds, exchangeIds, parseSeed, startRequest, targetProblem, targetSpec } from '../src/lib/target';

function option(change: Partial<OptionView> & Pick<OptionView, 'name' | 'type'>): OptionView {
  return { label: change.name, description: '', allowedValues: [], required: false, ...change };
}

const options: OptionView[] = [
  option({ name: 'name', type: 'string' }),
  option({ name: 'assertions', type: 'text', defaultValue: 'status' }),
  option({ name: 'drop', type: 'boolean', defaultValue: 'true' }),
  option({ name: 'count', type: 'integer', defaultValue: '3' }),
  option({ name: 'mode', type: 'choice', allowedValues: ['auto', 'request'], defaultValue: 'auto', required: true }),
  option({ name: 'flag', type: 'boolean' }),
];

describe('defaultValues', () => {
  it('pre-fills what the generator declares, and leaves a boolean without a default off', () => {
    expect(defaultValues(options)).toEqual({ assertions: 'status', drop: 'true', count: '3', mode: 'auto', flag: 'false' });
  });
});

describe('optionProblems', () => {
  it('has nothing to say about the defaults', () => {
    expect(optionProblems(options, defaultValues(options))).toEqual({});
  });

  it('asks for a required value, a whole number and one of the allowed values', () => {
    const problems = optionProblems(options, { count: '2.5', mode: 'nope' });

    expect(problems['count']).toBe('A whole number.');
    expect(problems['mode']).toContain('auto, request');
    expect(optionProblems(options, { mode: '' })['mode']).toBe('Required.');
    expect(optionProblems(options, { count: '-4', mode: 'auto' })).toEqual({});
  });
});

describe('collectValues', () => {
  it('sends strings by name, and leaves out what is blank so that it has its default', () => {
    const collected = collectValues(options, { name: '  my-test ', assertions: 'status\nvar-id\n', drop: 'false', count: '', mode: 'request', flag: 'false' });

    expect(collected).toEqual({ name: 'my-test', assertions: 'status\nvar-id\n', drop: 'false', mode: 'request', flag: 'false' });
  });
});

describe('targets', () => {
  const none = { reference: '', exchanges: '' };

  it('makes the target of the kind from what was typed', () => {
    expect(targetSpec('profile', { reference: ' http://x/P ', exchanges: '' })).toEqual({ kind: 'profile', reference: 'http://x/P', exchangeIds: [] });
    expect(targetSpec('exchange', { reference: 'ignored', exchanges: 'REQ-0001, REQ-0002\nREQ-0001' })).toEqual({ kind: 'exchange', exchangeIds: ['REQ-0001', 'REQ-0002'] });
    expect(targetSpec('server', none)).toEqual({ kind: 'server', exchangeIds: [] });
    expect(exchangeIds('')).toEqual([]);
    expect(targetSpec('capability-statement', { reference: 'http://x/metadata', exchanges: 'REQ-1 REQ-2', text: '  ' })).toEqual({ kind: 'capability-statement', exchangeIds: ['REQ-1'] });
    expect(targetSpec('capability-statement', { reference: '', exchanges: 'REQ-1', text: ' <CapabilityStatement/> ' })).toEqual({ kind: 'capability-statement', text: '<CapabilityStatement/>', exchangeIds: [] });
  });

  it('says what is missing', () => {
    expect(targetProblem('profile', none)).toContain('profile');
    expect(targetProblem('resource-type', { reference: 'Patient', exchanges: '' })).toBeUndefined();
    expect(targetProblem('exchange', none)).toContain('exchange');
    expect(targetProblem('exchange', { reference: '', exchanges: 'REQ-1' })).toBeUndefined();
    expect(targetProblem('capability-statement', none)).toContain('CapabilityStatement');
    expect(targetProblem('capability-statement', { reference: '', exchanges: '', text: '{}' })).toBeUndefined();
    expect(targetProblem('capability-statement', { reference: '', exchanges: 'REQ-3' })).toBeUndefined();
  });

  it('offers the kinds a generator accepts in a fixed order, and none that is unknown', () => {
    expect(acceptedKinds({ accepts: ['exchange', 'profile', 'something-new'] as GeneratorView['accepts'] })).toEqual(['profile', 'exchange']);
  });

  it('takes a seed that is a whole number or none', () => {
    expect(parseSeed('')).toEqual({});
    expect(parseSeed(' 42 ')).toEqual({ seed: 42 });
    expect(parseSeed('-1')).toEqual({ seed: -1 });
    expect(parseSeed('1.5').problem).toBeDefined();
    expect(parseSeed('abc').problem).toBeDefined();
  });

  it('builds the request for any generator from its form', () => {
    const generator: GeneratorView = {
      id: 'external', label: 'External', description: '', version: '1', accepts: ['profile'], versions: ['R4'], options, deterministic: false, local: false, enabled: true, builtIn: false,
    };

    expect(startRequest({ generator, suite: 'AT', version: '', kind: 'profile', target: { reference: 'http://x/P', exchanges: '' }, values: defaultValues(options), seed: '7' })).toEqual({
      generator: 'external',
      suite: 'AT',
      version: undefined,
      target: { kind: 'profile', reference: 'http://x/P', exchangeIds: [] },
      options: { assertions: 'status', drop: 'true', count: '3', mode: 'auto', flag: 'false' },
      seed: 7,
    });
  });
});
