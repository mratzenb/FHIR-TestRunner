// What the build must have produced for the page's CSP (ADR-0031): no inline script, no inline event handler, no style
// attribute, the nonce placeholder for the server to fill, and no use of eval in the bundle.
import { readFileSync, readdirSync } from 'node:fs';
import { join } from 'node:path';

const dist = 'target/classes/META-INF/resources';
const page = readFileSync(join(dist, 'index.html'), 'utf8');
const problems = [];

for (const match of page.matchAll(/<script\b([^>]*)>([\s\S]*?)<\/script>/gi)) {
  if (!/\bsrc=/.test(match[1]) || match[2].trim() !== '') problems.push(`inline script: ${match[0].slice(0, 80)}`);
}
if (/\son[a-z]+\s*=/i.test(page)) problems.push('an inline event handler attribute');
if (/\sstyle\s*=/i.test(page)) problems.push('a style attribute');
if (!page.includes('<meta name="csp-nonce" content="__CSP_NONCE__"')) problems.push('the csp-nonce meta with its placeholder');
if (/<(script|link)\b[^>]*\b(?:src|href)="https?:\/\//i.test(page)) problems.push('a resource from another origin');
if (!/<script\b[^>]*type="module"[^>]*src="\/assets\/[^"]+-[A-Za-z0-9_-]+\.js"/.test(page)) problems.push('the hashed bundle');

for (const file of readdirSync(join(dist, 'assets')).filter((f) => f.endsWith('.js'))) {
  const code = readFileSync(join(dist, 'assets', file), 'utf8');
  if (/\beval\s*\(/.test(code)) problems.push(`eval( in ${file}`);
  if (/new Function\s*\(/.test(code)) problems.push(`new Function( in ${file}`);
}

if (problems.length > 0) {
  console.error(`The built front end does not fit the CSP:\n- ${problems.join('\n- ')}`);
  process.exit(1);
}
console.log('The built front end fits the CSP: no inline script, handler or style attribute, no eval.');
