// Lab A05 checks that are not browser checks (provided). Usage: node scripts/a05-quality.mjs coverage|build
// Contract in labs/A05-angular-quality/EXERCISE.md. Prints one line per check and exits with the number failed.
import { spawnSync } from 'node:child_process';
import { existsSync, readdirSync, readFileSync, rmSync } from 'node:fs';
import { join } from 'node:path';

const LABS = ['a01-foundations', 'a02-payments', 'a03-security', 'a04-realtime'];
const results = [];
const check = (name, ok, detail = '') => results.push({ name, ok: Boolean(ok), detail });
const npx = (args) => spawnSync('npx', args, { stdio: 'inherit', shell: true }).status === 0;
const files = (dir) => readdirSync(dir, { recursive: true }).map((f) => join(dir, String(f)));

function coverage() {
  rmSync('coverage', { recursive: true, force: true });
  const ran = npx(['ng', 'test', '--watch=false', '--coverage', '--coverage-reporters=json-summary',
    ...LABS.map((l) => `--coverage-include=src/app/${l}/**/*.ts`)]);
  check('unit specs pass with coverage', ran);
  const summaryFile = !existsSync('coverage') ? null : files('coverage').find((f) => f.endsWith('coverage-summary.json'));
  const summary = summaryFile ? JSON.parse(readFileSync(summaryFile, 'utf8')) : {};
  if (!summaryFile) check('coverage report written (only when the specs pass)', false);
  for (const lab of LABS) {
    const entries = Object.entries(summary).filter(([file]) => file.replace(/\\/g, '/').includes(`/src/app/${lab}/`));
    const covered = entries.reduce((n, [, s]) => n + s.lines.covered, 0);
    const total = entries.reduce((n, [, s]) => n + s.lines.total, 0);
    const pct = total ? (100 * covered) / total : 0;
    check(`${lab}: line coverage >= 80 %`, pct >= 80, `${pct.toFixed(1)} %`);
    const componentSpecs = files(`src/app/${lab}`).filter((f) => f.endsWith('.spec.ts')
      && readFileSync(f, 'utf8').includes('@testing-library/angular'));
    check(`${lab}: at least one component spec with Testing Library`, componentSpecs.length > 0, `${componentSpecs.length}`);
  }
}

function build() {
  const angular = JSON.parse(readFileSync('angular.json', 'utf8')).projects['banking-ui'];
  const prod = angular.architect.build.configurations.production ?? {};
  const initial = (prod.budgets ?? []).find((b) => b.type === 'initial');
  check('production budget: initial maximumError <= 400kB', initial && kb(initial.maximumError) <= 400, initial?.maximumError);
  check('production build: autoCsp on', prod.security?.autoCsp === true || angular.architect.build.options.security?.autoCsp === true);
  const fr = angular.i18n?.locales?.fr;
  const xlf = typeof fr === 'string' ? fr : fr?.translation;
  check('i18n: fr locale with a translation file', xlf && existsSync(xlf), xlf);
  const units = xlf && existsSync(xlf) ? (readFileSync(xlf, 'utf8').match(/<target[ >]/g) ?? []).length : 0;
  check('i18n: at least 20 translated messages', units >= 20, `${units}`);
  const transUnits = xlf && existsSync(xlf) ? (readFileSync(xlf, 'utf8').match(/<trans-unit[ >]/g) ?? []).length : 0;
  check('i18n: every message has a French target (no silent English)', transUnits > 0 && transUnits === units, `${units}/${transUnits}`);
  check('i18n: missing translations fail the build', angular.architect.build.options.i18nMissingTranslation === 'error');
  rmSync('dist', { recursive: true, force: true });
  check('production build with --localize and budgets passes', npx(['ng', 'build', '--configuration', 'production', '--localize', '--stats-json']));
  const out = 'dist/banking-ui';
  const frIndex = join(out, 'browser', 'fr', 'index.html');
  const html = existsSync(frIndex) ? readFileSync(frIndex, 'utf8') : '';
  check('fr build: <html lang="fr">', /<html[^>]*lang="fr"/.test(html));
  check('fr build: CSP meta tag generated', /http-equiv="Content-Security-Policy"/i.test(html));
  const statsFile = ['browser-stats.json', 'stats.json'].map((f) => join(out, f)).find((f) => existsSync(f)) ?? null;
  const stats = statsFile ? JSON.parse(readFileSync(statsFile, 'utf8')) : { outputs: {} };
  const eager = [...initialFiles(stats.outputs)].flatMap((f) => Object.keys(stats.outputs[f].inputs ?? {}))
    .filter((i) => LABS.some((l) => i.includes(`src/app/${l}/`)));
  check('lazy loading: no lab code in the initial chunks', statsFile && eager.length === 0, eager.slice(0, 3).join(', '));
}

/** The initial bundle: main and polyfills plus everything they import statically (lazy chunks are dynamic imports). */
function initialFiles(outputs) {
  const seen = new Set();
  const visit = (file) => {
    if (seen.has(file) || !outputs[file]) return;
    seen.add(file);
    for (const i of outputs[file].imports ?? []) if (i.kind === 'import-statement') visit(i.path);
  };
  Object.entries(outputs).filter(([, o]) => /(^|\/)src\/main\.ts$|polyfills/.test(o.entryPoint ?? '')).forEach(([f]) => visit(f));
  return seen;
}

function kb(value = '') {
  const m = String(value).match(/^([\d.]+)\s*(kb|mb|b)$/i);
  if (!m) return Infinity;
  return Number(m[1]) * ({ kb: 1, mb: 1024, b: 1 / 1024 }[m[2].toLowerCase()]);
}

const part = { coverage, build }[process.argv[2]];
if (part) part(); else check(`unknown part ${process.argv[2]}`, false);
for (const r of results) console.log(`${r.ok ? 'PASS' : 'FAIL'}  ${r.name}${r.detail ? `  (${r.detail})` : ''}`);
process.exit(results.filter((r) => !r.ok).length);
