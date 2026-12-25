export type Route = 'explore' | 'author' | 'runs' | 'validators' | 'servers' | 'igs' | 'suites';

export const ROUTES: readonly Route[] = ['explore', 'author', 'runs', 'validators', 'servers', 'igs', 'suites'];

/** The page the address names (`#/servers`); the explorer if it names none that exists. */
export function parseRoute(hash: string): Route {
  const name = hash.replace(/^#\/?/, '').split(/[/?]/)[0];
  return ROUTES.find((route) => route === name) ?? 'explore';
}

export type AuthorSection = 'testscripts' | 'fixtures' | 'drafts' | 'generate';

export const AUTHOR_SECTIONS: readonly AuthorSection[] = ['testscripts', 'fixtures', 'drafts', 'generate'];

/** Where the author page is: the suite, the section and – for a draft or a fixture – which one is open. */
export interface AuthorRoute {
  suite: string | undefined;
  section: AuthorSection;
  id: string | undefined;
}

/** `#/author/<suite>/<section>/<id>`; every part after `author` is optional. */
export function parseAuthorRoute(hash: string): AuthorRoute {
  const parts = hash.replace(/^#\/?/, '').split('?')[0]?.split('/') ?? [];
  const [, suite, section, id] = parts.map((part) => safeDecode(part));
  return {
    suite: suite ? suite : undefined,
    section: AUTHOR_SECTIONS.find((s) => s === section) ?? 'testscripts',
    id: id ? id : undefined,
  };
}

export function authorHash(suite: string | undefined, section: AuthorSection = 'testscripts', id?: string): string {
  if (!suite) return '#/author';
  const parts = ['author', suite, section];
  if (id) parts.push(id);
  return `#/${parts.map(encodeURIComponent).join('/')}`;
}

/** `#/runs/<id>`: the id of the run whose detail is open, if the address names one. */
export function parseRunsRoute(hash: string): { id: string | undefined } {
  const parts = hash.replace(/^#\/?/, '').split('?')[0]?.split('/') ?? [];
  const id = parts[1] === undefined ? '' : safeDecode(parts[1]);
  return { id: id ? id : undefined };
}

export function runsHash(id?: string): string {
  return id ? `#/runs/${encodeURIComponent(id)}` : '#/runs';
}

function safeDecode(part: string): string {
  try {
    return decodeURIComponent(part);
  } catch {
    return part;
  }
}
