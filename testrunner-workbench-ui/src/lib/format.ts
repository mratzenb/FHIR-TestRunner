/** A JSON body indented for reading; anything else, or JSON that does not parse, as it is. */
export function prettyBody(content: string, format: string): string {
  if (format !== 'json') return content;
  try {
    return JSON.stringify(JSON.parse(content), null, 2);
  } catch {
    return content;
  }
}

/** How a status is to be coloured. */
export function statusClass(status: number): 'info' | 'ok' | 'redirect' | 'client-error' | 'server-error' | 'other' {
  if (status >= 100 && status < 200) return 'info';
  if (status >= 200 && status < 300) return 'ok';
  if (status >= 300 && status < 400) return 'redirect';
  if (status >= 400 && status < 500) return 'client-error';
  if (status >= 500 && status < 600) return 'server-error';
  return 'other';
}

/** 12 ms, 1.2 s. */
export function formatDuration(millis: number): string {
  return millis < 1000 ? `${millis} ms` : `${(millis / 1000).toFixed(1)} s`;
}

/** 512 B, 1.5 KB, 2.0 MB. */
export function formatSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

/** The language of the editor for a body of this format. */
export function editorLanguage(format: string): 'json' | 'xml' | 'text' {
  return format === 'json' ? 'json' : format === 'xml' ? 'xml' : 'text';
}
