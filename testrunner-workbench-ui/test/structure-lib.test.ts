import { describe, expect, it } from 'vitest';
import type { CheckSpec, FieldSpec, StructureAction } from '../src/api/types';
import { addAction, asksForValue, checkOf, choicesWith, clear, indexOfPath, initialValue, moreFields, movedTo, newTestName, operatorsOf, set, shownFields, valueOf } from '../src/lib/structure';

const check = (change: Partial<CheckSpec> & Pick<CheckSpec, 'name'>): CheckSpec => ({ label: change.name, description: '', type: 'string', choices: [], refers: 'none', example: 'x', operators: ['equals'], comparesWithValue: false, supported: true, ...change });
const field = (name: string, advanced = false, choices: string[] = []): FieldSpec => ({ name, label: name, description: '', type: 'string', choices, refers: 'none', advanced });
const action = (...fields: [string, string][]): StructureAction => ({ path: 'test[0].action[1]', kind: 'assert', summary: 's', fields: fields.map(([name, value]) => ({ name, value })), others: [] });

describe('the structured editor: what is shown', () => {
  it('reads the elements of an action, and finds its check among the checks of the schema – whatever they are called', () => {
    const a = action(['responseCode', '201'], ['warningOnly', 'false']);
    const schema = { checks: [check({ name: 'resource' }), check({ name: 'responseCode' })] };

    expect(valueOf(a, 'responseCode')).toBe('201');
    expect(valueOf(a, 'label')).toBe('');
    expect(checkOf(a, schema)?.name).toBe('responseCode');
    expect(checkOf(action(['label', 'x']), schema)).toBeUndefined();
  });

  it('shows what is not advanced and the advanced elements an action has, and keeps the others in a section of more', () => {
    const specs = [field('type'), field('label', true), field('url', true)];
    const a = action(['type', 'read'], ['url', 'x']);

    expect(shownFields(specs, a).map((s) => s.name)).toEqual(['type', 'url']);
    expect(moreFields(specs, a).map((s) => s.name)).toEqual(['label']);
  });

  it('offers the choices of a code and the value it has now if the editor does not offer it', () => {
    expect(choicesWith(field('c', false, ['a', 'b']), 'b')).toEqual(['a', 'b']);
    expect(choicesWith(field('c', false, ['a', 'b']), 'z')).toEqual(['a', 'b', 'z']);
    expect(choicesWith(field('c', false, ['a']), '')).toEqual(['a']);
  });

  it('offers the operators of a check, none if it has none, and asks for a value only where one is compared with', () => {
    const compares = check({ name: 'path', comparesWithValue: true, operators: ['equals', 'empty'] });
    const carries = check({ name: 'resource', operators: ['equals', 'notEquals'] });
    const ignores = check({ name: 'validateProfileId', operators: [] });

    expect(operatorsOf(carries)).toEqual(['equals', 'notEquals']);
    expect(operatorsOf(undefined)).toEqual([]);
    expect(asksForValue(compares, 'equals')).toBe(true);
    expect(asksForValue(carries, 'equals')).toBe(true);
    expect(asksForValue(carries, '')).toBe(false);
    expect(asksForValue(ignores, '')).toBe(false);
    expect(asksForValue(check({ name: 'expression', operators: ['eval', 'empty'], comparesWithValue: true }), 'empty')).toBe(true);
    expect(asksForValue(check({ name: 'minimumId', operators: ['equals'] }), 'empty')).toBe(false);
    expect(asksForValue(undefined, 'equals')).toBe(false);
  });

  it('starts a check that has just been chosen with its example, else the first id or profile it refers to', () => {
    const structure = { ids: ['patient', 'created'], profileIds: ['p1'] };

    expect(initialValue(check({ name: 'resource', example: 'Patient' }), structure)).toBe('Patient');
    expect(initialValue(check({ name: 'minimumId', example: '', refers: 'ids' }), structure)).toBe('patient');
    expect(initialValue(check({ name: 'minimumId', example: '', refers: 'ids' }), { ids: [], profileIds: [] })).toBe('fixture');
    expect(initialValue(check({ name: 'validateProfileId', example: '', refers: 'profiles' }), structure)).toBe('p1');
    expect(initialValue(check({ name: 'c', example: '', choices: ['a', 'b'] }), structure)).toBe('a');
  });
});

describe('the structured editor: the edits', () => {
  it('is an edit by the path of an element, with the value as text', () => {
    expect(set('test[0].action[1]', 'responseCode', '200')).toEqual({ op: 'set', path: 'test[0].action[1]', name: 'responseCode', value: '200', fields: {} });
    expect(clear('test[0]', 'name').op).toBe('clear');
    expect(addAction('test[0]', 'assert', { responseCode: '200' })).toEqual({ op: 'add-action', path: 'test[0]', kind: 'assert', index: undefined, fields: { responseCode: '200' } });
  });

  it('moves by a step within the list and never out of it', () => {
    expect(movedTo(1, -1, 3)).toBe(0);
    expect(movedTo(0, -1, 3)).toBeUndefined();
    expect(movedTo(2, 1, 3)).toBeUndefined();
    expect(movedTo(1, 1, 3)).toBe(2);
  });

  it('reads the index of an action or a test from its path, and names a new test after the count', () => {
    expect(indexOfPath('test[3].action[12]')).toBe(12);
    expect(indexOfPath('test[3]')).toBe(3);
    expect(indexOfPath('setup')).toBe(0);
    expect(newTestName(0)).toBe('test 1');
    expect(newTestName(2)).toBe('test 3');
  });
});
