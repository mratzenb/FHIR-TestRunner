export type Route = 'explore' | 'servers' | 'igs' | 'suites';

export const ROUTES: readonly Route[] = ['explore', 'servers', 'igs', 'suites'];

/** The page the address names (`#/servers`); the explorer if it names none that exists. */
export function parseRoute(hash: string): Route {
  const name = hash.replace(/^#\/?/, '').split(/[/?]/)[0];
  return ROUTES.find((route) => route === name) ?? 'explore';
}
