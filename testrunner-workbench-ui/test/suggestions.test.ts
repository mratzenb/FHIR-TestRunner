import { describe, expect, it } from 'vitest';
import type { SuggestionView } from '../src/api/types';
import { assertionsOption, exchangeRequest, initialSelection, outcomePill, toggled } from '../src/lib/suggestions';
import { emptyValidatorForm, igLines, validatorProfile } from '../src/lib/validators';

const suggestions: SuggestionView[] = [
  { id: 'status', label: 'The status is 200', kind: 'assertion', defaultOn: true, outcome: 'pass' },
  { id: 'contentType', label: 'Content type', kind: 'assertion', defaultOn: false, outcome: 'fail', message: 'differs' },
  { id: 'resourceType', label: 'It is a Patient', kind: 'assertion', defaultOn: false, outcome: 'error' },
  { id: 'variable', label: 'Keep the id', kind: 'variable', defaultOn: false },
];

describe('suggestions', () => {
  it('ticks only what is on by default – the status', () => {
    expect([...initialSelection(suggestions)]).toEqual(['status']);
  });

  it('gives the ids that are ticked, one per line, in the order of the list', () => {
    const selection = toggled(toggled(initialSelection(suggestions), 'variable', true), 'contentType', true);

    expect(assertionsOption(suggestions, selection)).toBe('status\ncontentType\nvariable');
    expect(assertionsOption(suggestions, toggled(selection, 'status', false))).toBe('contentType\nvariable');
    expect(assertionsOption(suggestions, new Set())).toBe('');
  });

  it('shows what the runner would decide, and nothing for a variable', () => {
    expect(suggestions.map((s) => outcomePill(s)?.label)).toEqual(['pass', 'fail', 'error', undefined]);
    expect(outcomePill(suggestions[0] as SuggestionView)?.tone).toBe('ok');
    expect(outcomePill(suggestions[1] as SuggestionView)?.tone).toBe('bad');
    expect(outcomePill(suggestions[2] as SuggestionView)?.tone).toBe('warn');
    expect(outcomePill({ ...(suggestions[3] as SuggestionView), outcome: 'pass' })).toBeUndefined();
  });

  it('starts the exchange generator for one exchange with the options of the form', () => {
    const request = exchangeRequest('REQ-0007', 'AT', suggestions, new Set(['status', 'variable']), { name: ' read ', fixtureSource: 'response', dropServerAssigned: false });

    expect(request).toEqual({
      generator: 'exchange',
      suite: 'AT',
      target: { kind: 'exchange', exchangeIds: ['REQ-0007'] },
      options: { assertions: 'status\nvariable', fixtureSource: 'response', dropServerAssigned: 'false', name: 'read' },
    });
    expect(exchangeRequest('REQ-1', 'AT', suggestions, new Set(['status']), { name: '', fixtureSource: 'auto', dropServerAssigned: true }).options).not.toHaveProperty('name');
  });
});

describe('validator form', () => {
  it('takes the IGs one per line, without blanks and repeats', () => {
    expect(igLines('hl7.fhir.r4.core#4.0.1\n\n  my.ig#1.0.0 \r\nhl7.fhir.r4.core#4.0.1')).toEqual(['hl7.fhir.r4.core#4.0.1', 'my.ig#1.0.0']);
  });

  it('makes an attached validator of the form', () => {
    const form = { ...emptyValidatorForm(), name: ' Local ', url: ' http://localhost:8082 ', igs: 'a#1\nb#2', allowRemote: true, note: ' ' };

    expect(validatorProfile(form)).toEqual({ id: '', name: 'Local', mode: 'attach', fhirVersion: 'R4', url: 'http://localhost:8082', igs: ['a#1', 'b#2'], allowRemote: true, note: undefined });
  });
});
