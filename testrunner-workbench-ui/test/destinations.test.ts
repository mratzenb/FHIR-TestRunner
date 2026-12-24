import { describe, expect, it } from 'vitest';
import type { TestScriptEntry } from '../src/api/types';
import { MAX_DESTINATION, describeMapping, destinationRows, mappingOf, unmappedIndexes } from '../src/lib/destinations';

const entry = (file: string, destinations: number[]): TestScriptEntry => ({ file, state: 'ok', tests: 1, destinations, problems: 0, warnings: 0, size: 1, modified: '2026-12-24T10:00:00Z' });

describe('the destinations of a suite', () => {
  it('lists every index a TestScript names and every index that is mapped, with the files that name it, in index order', () => {
    const rows = destinationRows([entry('a.json', [1, 2]), entry('b.json', [1]), entry('c.json', [])], { '3': 'extra', '1': 'one' });

    expect(rows).toEqual([
      { index: 1, files: ['a.json', 'b.json'], server: 'one' },
      { index: 2, files: ['a.json'], server: '' },
      { index: 3, files: [], server: 'extra' },
    ]);
  });

  it('writes the mapping the rows say, without the indexes that have no server', () => {
    expect(
      mappingOf([
        { index: 2, files: [], server: 'two' },
        { index: 1, files: ['a.json'], server: '' },
      ]),
    ).toEqual({ '2': 'two' });
  });

  it('says which indexes of a TestScript for several servers are not mapped – one that names a single index needs none', () => {
    const entries = [entry('a.json', [1, 2, 3]), entry('b.json', [4]), entry('c.json', [])];

    expect(unmappedIndexes(entries, { '1': 'x' })).toEqual([2, 3]);
    expect(unmappedIndexes(entries, { '1': 'x', '2': 'y', '3': 'z' })).toEqual([]);
  });

  it('describes a mapping for a table, in index order, and knows the limit of the server', () => {
    expect(describeMapping({ '10': 'ten', '2': 'two' })).toBe('2 → two, 10 → ten');
    expect(describeMapping({})).toBe('');
    expect(MAX_DESTINATION).toBe(20);
  });
});
