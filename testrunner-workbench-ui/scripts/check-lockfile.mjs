// The lockfile is committed and read by every build; it must name the public registry only. Generated through a company's
// mirror it names the mirror, which others cannot reach: replace its URL prefix with https://registry.npmjs.org/ (npm
// replaces that host with the configured registry when it installs).
import { readFileSync } from 'node:fs';

const lock = JSON.parse(readFileSync('package-lock.json', 'utf8'));
const strangers = new Set();
for (const [path, entry] of Object.entries(lock.packages ?? {})) {
  const resolved = entry.resolved;
  if (typeof resolved === 'string' && resolved.startsWith('http') && !resolved.startsWith('https://registry.npmjs.org/')) {
    strangers.add(`${path || '.'}: ${resolved}`);
  }
}
if (strangers.size > 0) {
  console.error(`package-lock.json names a registry other than https://registry.npmjs.org/:\n- ${[...strangers].slice(0, 5).join('\n- ')}`);
  process.exit(1);
}
console.log('package-lock.json names the public registry only.');
