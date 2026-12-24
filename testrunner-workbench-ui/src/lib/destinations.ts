import type { TestScriptEntry } from '../api/types';

/** The highest destination index a suite maps to a server; the server refuses more (ADR-0019). */
export const MAX_DESTINATION = 20;

/** One `TestScript.destination` index of a suite: who names it, and the server it is sent to. */
export interface DestinationRow {
  index: number;
  /** The TestScript files that name this index, in the order of the list. */
  files: string[];
  /** The server profile it is mapped to; empty if it is not. */
  server: string;
}

/**
 * The destinations of a suite (ADR-0019): every index that a TestScript of the suite names and every index the suite maps already, each with
 * the files that name it and its server, in index order. Only a TestScript that names more than one index addresses several servers – one
 * that names one index is sent to the suite's server unless that index is mapped – so a row shows which files need it.
 */
export function destinationRows(entries: readonly TestScriptEntry[], mapping: Readonly<Record<string, string>>): DestinationRow[] {
  const rows = new Map<number, DestinationRow>();
  const row = (index: number): DestinationRow => {
    let found = rows.get(index);
    if (!found) {
      found = { index, files: [], server: '' };
      rows.set(index, found);
    }
    return found;
  };
  for (const entry of entries) for (const index of entry.destinations) row(index).files.push(entry.file);
  for (const [key, server] of Object.entries(mapping)) {
    const index = Number(key);
    if (Number.isInteger(index)) row(index).server = server;
  }
  return [...rows.values()].sort((a, b) => a.index - b.index);
}

/** The mapping the rows say, in the shape the API takes: only the indexes that have a server. */
export function mappingOf(rows: readonly DestinationRow[]): Record<string, string> {
  const mapping: Record<string, string> = {};
  for (const row of rows) if (row.server !== '') mapping[String(row.index)] = row.server;
  return mapping;
}

/** The indexes a TestScript for several servers names and the suite does not map: a run reports that TestScript as an error. */
export function unmappedIndexes(entries: readonly TestScriptEntry[], mapping: Readonly<Record<string, string>>): number[] {
  const missing = new Set<number>();
  for (const entry of entries) {
    if (entry.destinations.length < 2) continue;
    for (const index of entry.destinations) if (!(String(index) in mapping)) missing.add(index);
  }
  return [...missing].sort((a, b) => a - b);
}

/** A mapping as one line for a table: {@code 1 → hapi, 2 → other}. */
export function describeMapping(mapping: Readonly<Record<string, string>>): string {
  return Object.entries(mapping)
    .sort(([a], [b]) => Number(a) - Number(b))
    .map(([index, server]) => `${index} → ${server}`)
    .join(', ');
}
