// Runs one lab's checks: its unit specs (Vitest through `ng test`) and its Playwright specs, always both.
// Usage: node scripts/check.mjs a01   (npm run check:a01). Exit code = number of failed parts.
import { spawnSync } from 'node:child_process';

const LABS = {
  a01: { unit: ['src/app/a01-foundations'], e2e: 'e2e/a01' },
  a02: { unit: ['src/app/a02-payments'], e2e: 'e2e/a02' },
  a03: { unit: ['src/app/core', 'src/app/a03-security'], e2e: 'e2e/a03' },
  a04: { unit: ['src/app/a04-realtime'], e2e: 'e2e/a04' },
  a05: { unit: [], quality: ['coverage', 'build'], e2e: 'e2e/a05' },
};
const lab = LABS[process.argv[2]];
if (!lab) {
  console.error(`usage: node scripts/check.mjs <${Object.keys(LABS).join('|')}>`);
  process.exit(2);
}
const run = (args) => spawnSync('npx', args, { stdio: 'inherit', shell: true }).status === 0;
const results = [];
if (lab.unit.length) {
  results.push(['unit specs', run(['ng', 'test', '--watch=false', ...lab.unit.map((p) => `--include=${p}`)])]);
}
for (const part of lab.quality ?? []) {
  results.push([part === 'build' ? 'production build' : 'coverage', spawnSync('node', ['scripts/a05-quality.mjs', part], { stdio: 'inherit' }).status === 0]);
}
results.push(['browser checks', run(['playwright', 'test', lab.e2e])]);
console.log(`\n== ${process.argv[2]}: ${results.map(([name, ok]) => `${name} ${ok ? 'PASS' : 'FAIL'}`).join(', ')}`);
process.exit(results.filter(([, ok]) => !ok).length);
