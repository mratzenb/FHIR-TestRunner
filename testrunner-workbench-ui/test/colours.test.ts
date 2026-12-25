/// <reference types="vite/client" />
import { describe, expect, it } from 'vitest';
import { colours } from '../src/ui/common';

const VIEWS = import.meta.glob<string>('../src/ui/*.ts', { query: '?raw', import: 'default', eager: true });

/** What the browsers draw a page on: white, and what they take for a dark one. */
const LIGHT = ['#ffffff'];
const DARK = ['#121212', '#1c1b22', '#1e1e1e'];

function luminance(hex: string): number {
  const [r, g, b] = [1, 3, 5].map((at) => parseInt(hex.slice(at, at + 2), 16) / 255).map((c) => (c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4)) as [number, number, number];
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

/** The contrast of WCAG 2: 1 is none, 21 is black on white; a text needs 4.5. */
function contrast(one: string, other: string): number {
  const [light, dark] = [luminance(one), luminance(other)].sort((a, b) => b - a) as [number, number];
  return (light + 0.05) / (dark + 0.05);
}

describe('the colours', () => {
  const pairs = [...colours.cssText.matchAll(/--([a-z]+): light-dark\((#[0-9a-f]{6}), (#[0-9a-f]{6})\)/g)].map((m) => ({ name: m[1], light: m[2] as string, dark: m[3] as string }));

  it('can be read on a light and on a dark page', () => {
    expect(contrast('#000000', '#ffffff')).toBeCloseTo(21);
    expect(pairs.map((p) => p.name)).toEqual(['accent', 'ok', 'warn', 'bad']);
    for (const { name, light, dark } of pairs) {
      for (const page of LIGHT) expect(contrast(light, page), `--${name} on ${page}`).toBeGreaterThan(4.5);
      for (const page of DARK) expect(contrast(dark, page), `--${name} on ${page}`).toBeGreaterThan(4.5);
    }
  });

  it('leave white text readable on a primary button', () => {
    const primary = /--primary: (#[0-9a-f]{6})/.exec(colours.cssText)?.[1] as string;
    expect(contrast('#ffffff', primary)).toBeGreaterThan(4.5);
  });

  it('are in one place: no view has a colour of its own for one scheme only', () => {
    const own = Object.entries(VIEWS)
      .filter(([file]) => !file.endsWith('/common.ts'))
      .flatMap(([file, source]) => [...source.replace(/light-dark\([^)]*\)/g, '').matchAll(/#[0-9a-f]{6}\b/g)].map((m) => `${file} ${m[0]}`));
    expect(own).toEqual([]);
  });
});
