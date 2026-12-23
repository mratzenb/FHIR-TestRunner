import { describe, expect, it } from 'vitest';
import { editorLanguage, formatDuration, formatSize, prettyBody, statusClass } from '../src/lib/format';
import { parseRoute } from '../src/lib/route';
import { readNonce } from '../src/lib/nonce';

describe('format', () => {
  it('indents JSON and leaves everything else alone', () => {
    expect(prettyBody('{"a":[1,2]}', 'json')).toBe('{\n  "a": [\n    1,\n    2\n  ]\n}');
    expect(prettyBody('{not json', 'json')).toBe('{not json');
    expect(prettyBody('<a/>', 'xml')).toBe('<a/>');
  });

  it('classes a status', () => {
    expect(statusClass(200)).toBe('ok');
    expect(statusClass(302)).toBe('redirect');
    expect(statusClass(404)).toBe('client-error');
    expect(statusClass(502)).toBe('server-error');
    expect(statusClass(0)).toBe('other');
  });

  it('writes durations and sizes', () => {
    expect(formatDuration(12)).toBe('12 ms');
    expect(formatDuration(1234)).toBe('1.2 s');
    expect(formatSize(512)).toBe('512 B');
    expect(formatSize(1536)).toBe('1.5 KB');
    expect(formatSize(2 * 1024 * 1024)).toBe('2.0 MB');
  });

  it('chooses the editor language by the format', () => {
    expect(editorLanguage('json')).toBe('json');
    expect(editorLanguage('xml')).toBe('xml');
    expect(editorLanguage('other')).toBe('text');
  });
});

describe('route', () => {
  it('reads the page from the address and falls back to the explorer', () => {
    expect(parseRoute('#/servers')).toBe('servers');
    expect(parseRoute('#igs')).toBe('igs');
    expect(parseRoute('#/suites?x=1')).toBe('suites');
    expect(parseRoute('')).toBe('explore');
    expect(parseRoute('#/nonsense')).toBe('explore');
  });
});

describe('nonce', () => {
  it('is what the server put into the page, and none where nothing did', () => {
    document.head.innerHTML = '<meta name="csp-nonce" content="abc123">';
    expect(readNonce(document)).toBe('abc123');
    document.head.innerHTML = '<meta name="csp-nonce" content="__CSP_NONCE__">';
    expect(readNonce(document)).toBeUndefined();
    document.head.innerHTML = '';
    expect(readNonce(document)).toBeUndefined();
  });
});
