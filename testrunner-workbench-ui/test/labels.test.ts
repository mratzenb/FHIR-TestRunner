/// <reference types="vite/client" />
import { describe, expect, it } from 'vitest';

/** The source of every view: what it renders depends on state, so its templates are read, not one rendering of them. */
const VIEWS = import.meta.glob<string>('../src/ui/*.ts', { query: '?raw', import: 'default', eager: true });

interface Tag {
  name: string;
  attributes: string;
  start: number;
  line: number;
}

/** The start tags of these names. A tag ends at the first `>` outside `${…}`: a listener has one in its arrow. */
function tags(source: string, names: string): Tag[] {
  return [...source.matchAll(new RegExp(`<(${names})(?=[\\s>])`, 'g'))].map((match) => {
    let depth = 0;
    let end = match.index;
    while (end < source.length && (depth > 0 || source[end] !== '>')) {
      if (source[end] === '{') depth++;
      if (source[end] === '}') depth--;
      end++;
    }
    return { name: match[1] as string, attributes: source.slice(match.index, end), start: match.index, line: source.slice(0, match.index).split('\n').length };
  });
}

function attribute(tag: Tag, name: string): string | undefined {
  const match = new RegExp(`\\s${name}=("[^"]*"|\\$\\{[^}]*\\})`).exec(tag.attributes);
  return match?.[1];
}

/** What a screen reader cannot announce, and labels that lead nowhere. A placeholder is no name: it is gone when one types. */
function problems(file: string, source: string): string[] {
  const labels = tags(source, 'label').map((label) => ({ ...label, end: source.indexOf('</label>', label.start) }));
  const fields = tags(source, 'input|select|textarea|wb-editor');
  const found: string[] = [];
  for (const field of fields) {
    const id = attribute(field, 'id');
    const given = field.name === 'wb-editor' ? ['label'] : ['aria-label', 'title']; // the editor names the field inside it
    const named =
      given.some((name) => attribute(field, name) !== undefined) ||
      labels.some((label) => (field.start > label.start && field.start < label.end) || (id !== undefined && attribute(label, 'for') === id));
    if (!named) found.push(`${file}:${field.line} <${field.name}> has no label`);
  }
  for (const label of labels) {
    const target = attribute(label, 'for');
    const leads = target === undefined ? fields.some((field) => field.start > label.start && field.start < label.end) : fields.some((field) => attribute(field, 'id') === target);
    if (!leads) found.push(`${file}:${label.line} <label> has no field`);
  }
  return found;
}

describe('the fields of the views', () => {
  it('have a name a screen reader can announce, and a label that leads to its field', () => {
    expect(Object.keys(VIEWS).length).toBeGreaterThan(20);

    expect(Object.entries(VIEWS).flatMap(([file, source]) => problems(file.replace('../src/ui/', ''), source))).toEqual([]);
  });

  it('are found by this test: without a label, with a label that names another id, and with one of each allowed kind', () => {
    const source = [
      '<label>Name</label><input @input=${(e) => set({ a: 1 })} />',
      '<label for="a">A</label><input id="b" placeholder="x" />',
      '<label for="c">C</label><select id="c"></select>',
      '<label for=${id}>D</label><textarea id=${id}></textarea>',
      '<label>E <input @input=${(e) => set(e)} /></label>',
      '<input aria-label="F" /><select title="G"></select><wb-editor label="H"></wb-editor>',
    ].join('\n');

    expect(problems('x', source)).toEqual(['x:1 <input> has no label', 'x:2 <input> has no label', 'x:1 <label> has no field', 'x:2 <label> has no field']);
  });
});
