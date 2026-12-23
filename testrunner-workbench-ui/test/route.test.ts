import { describe, expect, it } from 'vitest';
import { AUTHOR_SECTIONS, ROUTES, authorHash, parseAuthorRoute, parseRoute, parseRunsRoute, runsHash } from '../src/lib/route';

describe('parseRoute', () => {
  it('knows the pages of P2 and P3 and falls back to the explorer', () => {
    expect(parseRoute('#/author')).toBe('author');
    expect(parseRoute('#/author/AT-Core/drafts/DRAFT-1')).toBe('author');
    expect(parseRoute('#/runs')).toBe('runs');
    expect(parseRoute('#/runs/run_20261223_100000')).toBe('runs');
    expect(parseRoute('#/validators')).toBe('validators');
    expect(parseRoute('#/servers')).toBe('servers');
    expect(parseRoute('#/nothing')).toBe('explore');
    expect(parseRoute('')).toBe('explore');
  });

  it('puts Runs after Author', () => {
    expect(ROUTES.indexOf('runs')).toBe(ROUTES.indexOf('author') + 1);
  });
});

describe('runs address', () => {
  it('names the run that is open', () => {
    expect(parseRunsRoute('#/runs/run_20261223_100000')).toEqual({ id: 'run_20261223_100000' });
    expect(parseRunsRoute('#/runs/check_20261223_100000?x=1')).toEqual({ id: 'check_20261223_100000' });
  });

  it('has no run open at #/runs, #/runs/ and where the address is another page', () => {
    expect(parseRunsRoute('#/runs')).toEqual({ id: undefined });
    expect(parseRunsRoute('#/runs/')).toEqual({ id: undefined });
    expect(parseRunsRoute('')).toEqual({ id: undefined });
  });

  it('round-trips what runsHash writes, including an id that needs encoding', () => {
    expect(runsHash('run_1')).toBe('#/runs/run_1');
    expect(runsHash()).toBe('#/runs');
    expect(runsHash('')).toBe('#/runs');
    for (const id of ['run_1', 'a b', 'a/b', '100%', '../x', 'é']) {
      expect(parseRunsRoute(runsHash(id))).toEqual({ id });
    }
    expect(runsHash('a/b')).toBe('#/runs/a%2Fb');
  });

  it('survives an address that is not valid percent-encoding', () => {
    expect(parseRunsRoute('#/runs/%E0%A4%A')).toEqual({ id: '%E0%A4%A' });
  });
});

describe('author address', () => {
  it('keeps the suite, the section and the draft in the hash', () => {
    expect(parseAuthorRoute('#/author/AT-Core/drafts/DRAFT-0001')).toEqual({ suite: 'AT-Core', section: 'drafts', id: 'DRAFT-0001' });
    expect(parseAuthorRoute('#/author/AT-Core/fixtures')).toEqual({ suite: 'AT-Core', section: 'fixtures', id: undefined });
  });

  it('starts at the TestScripts, without a suite, and ignores a section it does not have', () => {
    expect(parseAuthorRoute('#/author')).toEqual({ suite: undefined, section: 'testscripts', id: undefined });
    expect(parseAuthorRoute('#/author/s/unknown')).toEqual({ suite: 's', section: 'testscripts', id: undefined });
  });

  it('round-trips what authorHash writes, including names that need encoding', () => {
    for (const section of AUTHOR_SECTIONS) {
      expect(parseAuthorRoute(authorHash('my suite', section, 'a/b'))).toEqual({ suite: 'my suite', section, id: 'a/b' });
    }
    expect(authorHash('AT-Core', 'drafts', 'DRAFT-1')).toBe('#/author/AT-Core/drafts/DRAFT-1');
    expect(authorHash(undefined)).toBe('#/author');
  });

  it('survives an address that is not valid percent-encoding', () => {
    expect(parseAuthorRoute('#/author/%E0%A4%A/fixtures').suite).toBe('%E0%A4%A');
  });
});
