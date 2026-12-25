/// <reference types="vite/client" />
import { describe, expect, it } from 'vitest';

const VIEWS = import.meta.glob<string>('../src/ui/*.ts', { query: '?raw', import: 'default', eager: true });

/** `.row` is a flex box. A cell that is one is no table cell any more: it is as high as its content, and so its border is too high. */
function cellsThatAreRows(file: string, source: string): string[] {
  return [...source.matchAll(/<(?:td|th|tr)\s[^>]*class="(?:[^"]*\s)?row(?:\s[^"]*)?"/g)].map((match) => `${file}:${source.slice(0, match.index).split('\n').length} ${match[0]}`);
}

describe('the tables of the views', () => {
  it('have cells that stay cells: a row of buttons or pills is inside the cell', () => {
    expect(Object.keys(VIEWS).length).toBeGreaterThan(20);
    expect(Object.entries(VIEWS).flatMap(([file, source]) => cellsThatAreRows(file, source))).toEqual([]);
  });

  it('are searched for what breaks them', () => {
    expect(cellsThatAreRows('a.ts', '<tr>\n<td class="row">')).toEqual(['a.ts:2 <td class="row"']);
    expect(cellsThatAreRows('a.ts', '<td class="mono row">')).toHaveLength(1);
    expect(cellsThatAreRows('a.ts', '<td class="rows"><div class="row">')).toEqual([]);
  });
});
