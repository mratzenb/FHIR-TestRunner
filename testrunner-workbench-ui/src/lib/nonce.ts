const PLACEHOLDER = '__CSP_NONCE__';

/** The nonce the server put into the page for CodeMirror's styles; none in development, where nothing fills it in. */
export function readNonce(doc: Document): string | undefined {
  const content = doc.querySelector('meta[name="csp-nonce"]')?.getAttribute('content') ?? '';
  return content === '' || content === PLACEHOLDER ? undefined : content;
}
