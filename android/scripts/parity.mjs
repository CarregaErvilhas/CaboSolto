// Usage: node scripts/parity.mjs ../volta.js, from android/
// Downloads the two public files and writes what volta.js makes of them, for ParityTest.
import { mkdirSync, writeFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { pathToFileURL } from 'node:url';

const { CONFIRM_URL, SITES_URL, missions, sendLinks } = await import(pathToFileURL(resolve(process.argv[2])));
const dir = new URL('../core/build/parity/', import.meta.url);
mkdirSync(dir, { recursive: true });
const [sites, confirm] = await Promise.all([SITES_URL, CONFIRM_URL].map(async (u) => {
  const r = await fetch(u);
  if (!r.ok) throw new Error(`${u}: ${r.status}`);
  return r.text();
})).catch((e) => {
  // Its own exit code: the files being down says nothing about the app.
  console.error(e);
  process.exit(75);
});
writeFileSync(new URL('sites.json', dir), sites);
writeFileSync(new URL('confirm.json', dir), confirm);
// One place a line, whatever a text has in it: the same in ParityTest.
const flat = (s) => s.replaceAll('\n', '\\n').replaceAll('\r', '\\r');
const lines = missions(JSON.parse(sites), JSON.parse(confirm)).map((p) => [
  p.id, p.name || '', p.city || '', p.photo, p.maybe,
  p.asks.map((a) => `${a.id}:${a.text.length}:${a.lead}:${flat(a.hints.map((h) => `${h.pt}/${h.en}`).join('|'))}`).join(','),
  sendLinks(p, 'pt').page, sendLinks(p, 'en').photo,
].join('\t'));
writeFileSync(new URL('expected.txt', dir), lines.map((l) => `${l}\n`).join(''));
console.log(`${lines.length} places`);
