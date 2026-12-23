import type { StartGeneration, SuggestionView } from '../api/types';
import type { Pill } from './validation';

export const FIXTURE_SOURCES = ['auto', 'request', 'response', 'none'] as const;

/** What the author chose besides the assertions, for the generator that turns an exchange into a TestScript. */
export interface ExchangeOptions {
  name: string;
  fixtureSource: (typeof FIXTURE_SOURCES)[number];
  dropServerAssigned: boolean;
}

export const EXCHANGE_GENERATOR = 'exchange';

/** The start of the generation of a TestScript from one exchange, with only the assertions that are ticked. */
export function exchangeRequest(
  exchangeId: string,
  suite: string,
  suggestions: readonly SuggestionView[],
  selection: ReadonlySet<string>,
  options: ExchangeOptions,
): StartGeneration {
  const chosen: Record<string, string> = {
    assertions: assertionsOption(suggestions, selection),
    fixtureSource: options.fixtureSource,
    dropServerAssigned: String(options.dropServerAssigned),
  };
  if (options.name.trim() !== '') chosen['name'] = options.name.trim();
  return { generator: EXCHANGE_GENERATOR, suite, target: { kind: 'exchange', exchangeIds: [exchangeId] }, options: chosen };
}

/** The suggestions that are ticked at first: only those the API says are on by default (the status). */
export function initialSelection(suggestions: readonly SuggestionView[]): Set<string> {
  return new Set(suggestions.filter((s) => s.defaultOn).map((s) => s.id));
}

export function toggled(selection: ReadonlySet<string>, id: string, on: boolean): Set<string> {
  const next = new Set(selection);
  if (on) next.add(id);
  else next.delete(id);
  return next;
}

/** The value of the generator's `assertions` option: the ids chosen, one per line, in the order they are listed. */
export function assertionsOption(suggestions: readonly SuggestionView[], selection: ReadonlySet<string>): string {
  return suggestions
    .filter((s) => selection.has(s.id))
    .map((s) => s.id)
    .join('\n');
}

/** What the runner would decide about a suggestion; a variable has no preview. */
export function outcomePill(suggestion: SuggestionView): Pill | undefined {
  if (suggestion.kind === 'variable' || suggestion.outcome === undefined) return undefined;
  if (suggestion.outcome === 'pass') return { tone: 'ok', label: 'pass' };
  if (suggestion.outcome === 'fail') return { tone: 'bad', label: 'fail' };
  return { tone: 'warn', label: 'error' };
}
