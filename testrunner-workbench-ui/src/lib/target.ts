import type { GeneratorView, StartGeneration, TargetSpec } from '../api/types';
import { collectValues, type OptionValues } from './options';

export type TargetKind = TargetSpec['kind'];

export const TARGET_KINDS: readonly TargetKind[] = ['profile', 'resource-type', 'capability-statement', 'server', 'exchange'];

export const TARGET_LABELS: Record<TargetKind, string> = {
  profile: 'a profile (canonical URL)',
  'resource-type': 'a resource type',
  'capability-statement': 'a CapabilityStatement',
  server: 'a server (its id in the workbench)',
  exchange: 'an exchange of the explorer',
};

/**
 * What the author typed for a target: a reference, exchange ids, or – for a CapabilityStatement – its text. A CapabilityStatement is data: the text
 * pasted, or the one exchange of the explorer that read it (<code>GET …/metadata</code>); never a URL for the generator to fetch.
 */
export interface TargetInput {
  reference: string;
  exchanges: string;
  text?: string;
}

/** The kinds of target a generator accepts, those this front end knows, in a fixed order. */
export function acceptedKinds(generator: Pick<GeneratorView, 'accepts'>): TargetKind[] {
  return TARGET_KINDS.filter((kind) => (generator.accepts as readonly string[]).includes(kind));
}

/** The ids of exchanges typed one per line or separated by commas or blanks. */
export function exchangeIds(text: string): string[] {
  return [...new Set(text.split(/[\s,;]+/).filter((id) => id !== ''))];
}

export function targetSpec(kind: TargetKind, input: TargetInput): TargetSpec {
  if (kind === 'exchange') return { kind, exchangeIds: exchangeIds(input.exchanges) };
  if (kind === 'capability-statement') {
    const text = (input.text ?? '').trim();
    if (text !== '') return { kind, text, exchangeIds: [] };
    return { kind, exchangeIds: exchangeIds(input.exchanges).slice(0, 1) };
  }
  const reference = input.reference.trim();
  return reference === '' ? { kind, exchangeIds: [] } : { kind, reference, exchangeIds: [] };
}

/** What is missing from the target, or nothing. */
export function targetProblem(kind: TargetKind, input: TargetInput): string | undefined {
  if (kind === 'exchange') return exchangeIds(input.exchanges).length === 0 ? 'Give the id of an exchange of the explorer (REQ-0001).' : undefined;
  if (kind === 'capability-statement') {
    return (input.text ?? '').trim() === '' && exchangeIds(input.exchanges).length === 0
      ? 'Paste the CapabilityStatement, or give the id of the exchange of the explorer that read it (GET …/metadata).'
      : undefined;
  }
  if (input.reference.trim() === '') return `Say which ${TARGET_LABELS[kind].replace(/ \(.*\)$/, '')}.`;
  return undefined;
}

/** A seed is a whole number, or left out. */
export function parseSeed(text: string): { seed?: number; problem?: string } {
  const trimmed = text.trim();
  if (trimmed === '') return {};
  const seed = Number(trimmed);
  return /^-?\d+$/.test(trimmed) && Number.isSafeInteger(seed) ? { seed } : { problem: 'The seed is a whole number.' };
}

export interface GenerationForm {
  generator: GeneratorView;
  suite: string;
  version: string;
  kind: TargetKind;
  target: TargetInput;
  values: OptionValues;
  seed: string;
}

/** What the form asks for, as the API takes it. */
export function startRequest(form: GenerationForm): StartGeneration {
  const { seed } = parseSeed(form.seed);
  const options = collectValues(form.generator.options, form.values);
  return {
    generator: form.generator.id,
    suite: form.suite,
    version: form.version === '' ? undefined : form.version,
    target: targetSpec(form.kind, form.target),
    options,
    seed,
  };
}
