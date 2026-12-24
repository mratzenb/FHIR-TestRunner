import type { CheckSpec, FieldSpec, Structure, StructureAction, StructureEdit, StructureSchema } from '../api/types';

/**
 * The structured editor of a TestScript (ADR-0034, ADR-0028 P4), as pure functions: the form is drawn from the schema the server gives –
 * nothing here knows an element, a check or an operator by name – and every change is an edit by the path of an element, which the server
 * makes in the text. What is shown is what the server described.
 */

/** The value of an element of an action as text, empty if it has none. */
export function valueOf(action: StructureAction, name: string): string {
  return action.fields.find((f) => f.name === name)?.value ?? '';
}

/** Whether an action has the element. */
export function has(action: StructureAction, name: string): boolean {
  return action.fields.some((f) => f.name === name);
}

/** The kind of check of an assertion – the one of the schema's checks that it has – or undefined if it has none. */
export function checkOf(action: StructureAction, schema: Pick<StructureSchema, 'checks'>): CheckSpec | undefined {
  return schema.checks.find((check) => has(action, check.name));
}

/** The elements of an action to show: those that are not advanced, and the advanced ones it has. */
export function shownFields(specs: readonly FieldSpec[], action: StructureAction): FieldSpec[] {
  return specs.filter((spec) => !spec.advanced || has(action, spec.name));
}

/** The advanced elements an action does not have: what a "more" section offers. */
export function moreFields(specs: readonly FieldSpec[], action: StructureAction): FieldSpec[] {
  return specs.filter((spec) => spec.advanced && !has(action, spec.name));
}

/** The choices of a code element: its own, and the value it has now if that is none of them (a TestScript may say what the editor does not offer). */
export function choicesWith(spec: Pick<FieldSpec, 'choices'>, current: string): string[] {
  return current !== '' && !spec.choices.includes(current) ? [...spec.choices, current] : [...spec.choices];
}

/** The operators to offer for a check: its own, the default first; none if it ignores them or the runner cannot evaluate it. */
export function operatorsOf(check: CheckSpec | undefined): string[] {
  return check ? [...check.operators] : [];
}

/** Whether the value of an assertion is asked for: the check compares with one, or the operator names an expected value. */
export function asksForValue(check: CheckSpec | undefined, operator: string): boolean {
  if (!check) return false;
  return check.comparesWithValue || (operator !== '' && !['empty', 'notEmpty', 'eval'].includes(operator) && check.operators.length > 0);
}

/** The value a check that has just been chosen starts with: its example, else the first id or profile it refers to. */
export function initialValue(check: CheckSpec, structure: Pick<Structure, 'ids' | 'profileIds'>): string {
  if (check.example !== '') return check.example;
  if (check.refers === 'ids') return structure.ids[0] ?? 'fixture';
  if (check.refers === 'profiles') return structure.profileIds[0] ?? 'profile';
  return check.choices[0] ?? 'x';
}

// ---- the edits

export const set = (path: string, name: string, value: string): StructureEdit => ({ op: 'set', path, name, value, fields: {} });
export const clear = (path: string, name: string): StructureEdit => ({ op: 'clear', path, name, fields: {} });
export const addAction = (part: string, kind: 'operation' | 'assert', fields: Record<string, string>, index?: number): StructureEdit => ({ op: 'add-action', path: part, kind, index, fields });
export const removeAction = (path: string): StructureEdit => ({ op: 'remove-action', path, fields: {} });
export const moveAction = (path: string, index: number): StructureEdit => ({ op: 'move-action', path, index, fields: {} });
export const addTest = (name: string): StructureEdit => ({ op: 'add-test', name, fields: {} });
export const removeTest = (path: string): StructureEdit => ({ op: 'remove-test', path, fields: {} });
export const moveTest = (path: string, index: number): StructureEdit => ({ op: 'move-test', path, index, fields: {} });

/** The position an action or a test moves to by `delta`, or undefined if it would leave the list. */
export function movedTo(index: number, delta: number, count: number): number | undefined {
  const to = index + delta;
  return to < 0 || to >= count ? undefined : to;
}

/** The index of an action or a test in its path: `test[1].action[2]` is 2, `test[1]` is 1. */
export function indexOfPath(path: string): number {
  const match = /\[(\d+)]$/.exec(path);
  return match ? Number(match[1]) : 0;
}

/** The name for a new test: `test 2` when the TestScript has one. */
export function newTestName(count: number): string {
  return `test ${count + 1}`;
}
