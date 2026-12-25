import { afterEach, describe, expect, it } from 'vitest';
import type { WbEditor } from '../src/ui/editor';
import { flush, mount } from './helpers';

// the real editor, in jsdom: enough of a layout for the state and the decorations, which is what the markers are
await import('../src/ui/editor');

if (!('getClientRects' in Range.prototype)) {
  Object.assign(Range.prototype, { getClientRects: () => [], getBoundingClientRect: () => ({ top: 0, left: 0, right: 0, bottom: 0, width: 0, height: 0 }) });
}
// jsdom has no execCommand, which CodeMirror calls when it takes the focus
Object.assign(document, { execCommand: () => false });

describe('wb-editor markers', () => {
  afterEach(() => (document.body.innerHTML = ''));

  const lines = (editor: WbEditor) => [...(editor.shadowRoot?.querySelectorAll('.cm-line') ?? [])] as HTMLElement[];

  it('marks the lines it is given, with the severity, and the one that is active', async () => {
    const editor = mount<WbEditor>('wb-editor', { value: 'a\nb\nc\nd', language: 'text' });
    await flush(editor);

    editor.markers = [
      { line: 2, severity: 'error', message: 'Missing status' },
      { line: 4, severity: 'warning', message: 'Consider', active: true },
    ];
    await flush(editor);

    const marked = lines(editor).map((line) => [...line.classList].filter((c) => c.startsWith('wb-mark')));
    expect(marked[0]).toEqual([]);
    expect(marked[1]).toEqual(['wb-mark', 'wb-mark-error']);
    expect(marked[2]).toEqual([]);
    expect(marked[3]).toEqual(['wb-mark', 'wb-mark-warning', 'wb-mark-active']);
    expect(lines(editor)[1]?.getAttribute('title')).toBe('Missing status');
  });

  it('ignores a line the text does not have and drops the marks when they are cleared', async () => {
    const editor = mount<WbEditor>('wb-editor', { value: 'a\nb', language: 'text', markers: [{ line: 9, severity: 'error', message: 'x' }, { line: 1, severity: 'error', message: 'y' }] });
    await flush(editor);

    expect(lines(editor).filter((line) => line.classList.contains('wb-mark'))).toHaveLength(1);
    editor.markers = [];
    await flush(editor);

    expect(lines(editor).filter((line) => line.classList.contains('wb-mark'))).toHaveLength(0);
  });

  it('keeps the marks on their lines when the text is replaced, and shows a line on request', async () => {
    const editor = mount<WbEditor>('wb-editor', { value: 'a\nb\nc', language: 'text', markers: [{ line: 3, severity: 'error', message: 'z' }] });
    await flush(editor);

    editor.reveal(3, 1);
    editor.reveal(99);
    editor.value = 'a\nb\nc\nd';
    await flush(editor);

    expect(lines(editor)[2]?.classList.contains('wb-mark-error')).toBe(true);
  });
});

describe('wb-editor label', () => {
  afterEach(() => (document.body.innerHTML = ''));

  it('names the text field inside the editor, and follows a change', async () => {
    const editor = mount<WbEditor>('wb-editor', { value: 'a', label: 'The fixture' });
    await flush(editor);
    const field = () => editor.shadowRoot?.querySelector('.cm-content');

    expect(field()?.getAttribute('aria-label')).toBe('The fixture');

    editor.label = 'The TestScript';
    await flush(editor);
    expect(field()?.getAttribute('aria-label')).toBe('The TestScript');
  });
});
