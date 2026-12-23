import { describe, expect, it } from 'vitest';
import { AUTHOR_SECTIONS, authorHash, parseAuthorRoute, parseRoute } from '../src/lib/route';

describe('parseRoute', () => {
  it('knows the pages of P2 and falls back to the explorer', () => {
    expect(parseRoute('#/author')).toBe('author');
    expect(parseRoute('#/author/AT-Core/drafts/DRAFT-1')).toBe('author');
    expect(parseRoute('#/validators')).toBe('validators');
    expect(parseRoute('#/servers')).toBe('servers');
    expect(parseRoute('#/nothing')).toBe('explore');
    expect(parseRoute('')).toBe('explore');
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
