import { describe, expect, it } from 'vitest';
import { mapToRows, rowsToMap } from '../src/lib/headers';

describe('header rows', () => {
  it('leave blank rows out and keep the last value of a repeated name', () => {
    expect(
      rowsToMap([
        { name: ' Accept ', value: 'application/fhir+json' },
        { name: '', value: 'ignored' },
        { name: 'X-Test', value: '1' },
        { name: 'X-Test', value: '2' },
      ]),
    ).toEqual({ Accept: 'application/fhir+json', 'X-Test': '2' });
  });

  it('come from a map sorted by name with a blank row to type into', () => {
    expect(mapToRows({ b: '2', a: '1' })).toEqual([
      { name: 'a', value: '1' },
      { name: 'b', value: '2' },
      { name: '', value: '' },
    ]);
    expect(mapToRows(undefined)).toEqual([{ name: '', value: '' }]);
  });
});
