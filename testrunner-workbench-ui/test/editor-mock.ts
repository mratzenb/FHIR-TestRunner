// CodeMirror needs a layout engine; this stand-in is enough to test the views around it. It records what a view asks of it.
export const revealed: { line: number; col?: number }[] = [];

if (!customElements.get('wb-editor')) {
  customElements.define(
    'wb-editor',
    class extends HTMLElement {
      reveal(line: number, col?: number): void {
        revealed.push({ line, col });
      }
    },
  );
}
