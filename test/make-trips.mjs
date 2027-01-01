// Writes fixtures/trips.json: trips, links and typed starts, with what volta.js, volta-ui.js and
// site/nominatim.js answer to each. test/trips.test.mjs checks that they still do, and the Android
// app's tests (android/core) that its Kotlin does too. When the engine changes on purpose:
//
//   node test/make-trips.mjs
import { writeFileSync } from 'node:fs';
import { answers } from './trips.mjs';

// Scattered without symmetry: two places that tie would be picked by the last bit of a sine.
let seed = 20;
const random = () => { seed = (seed * 48271) % 2147483647; return seed / 2147483647; };
const START = { lat: 41.15712, lon: -8.57934 };
const around = (n, prefix, km) => Array.from({ length: n }, (_, i) => {
  const [turn, away] = [random() * 2 * Math.PI, Math.sqrt(random()) * km];
  const kind = i % 5;
  return {
    id: `${prefix}-${String(i).padStart(5, '0')}`, name: `${prefix} ${i}`,
    lat: Number((START.lat + (Math.sin(turn) * away) / 111.2).toFixed(5)), lon: Number((START.lon + (Math.cos(turn) * away) / 83.7).toFixed(5)),
    ...(kind === 3 ? {} : { photo: true }), ...(kind >= 3 ? { asks: [{ id: `${prefix}-${i}`, text: ['?'] }] } : {}),
  };
});
const places = [
  ...around(70, 'EDP-PRT', 2.5), ...around(60, 'OSM-w', 9), ...around(40, 'CNF-x', 60),
  // Nothing wanted there: never a stop.
  { id: 'EZC-PRT-00001', name: 'Done', lat: 41.1572, lon: -8.5794 },
];
const near = places.filter((p) => p.photo).slice(0, 12).map((p) => p.id);

const plans = [
  ...['foot', 'micro', 'car'].flatMap((mode) => [{ minutes: 30 }, { minutes: 60 }, { minutes: 240 }, { km: 7.5 }, { minutes: 120, km: 4 }].map((o) => ({ start: START, mode, ...o }))),
  { start: START, mode: 'foot', minutes: 60, stops: 3 }, { start: START, mode: 'car', minutes: 480, km: 300 },
  { start: START, mode: 'foot', minutes: 60, skip: near }, { start: { lat: 41.2, lon: -8.5 }, mode: 'car', minutes: 90 },
  { start: { lat: 37, lon: -8 }, mode: 'foot', minutes: 60 },
];
const resumes = [
  { mode: 'foot', ids: near.slice(0, 5) }, { mode: 'car', ids: [near[3], 'GONE-00001', near[1], near[3], 'GONE-00002'] }, { mode: 'micro', ids: ['GONE-00001'] },
];
const routes = [[0, 1], [1, 3], [1, 9], [1, 10], [1, 24], [0, 24]].map(([start, n]) => ({
  start: start ? { lat: 41, lon: -8.5 } : null, mode: ['foot', 'micro', 'car'][n % 3], stops: Array.from({ length: n }, (_, i) => ({ lat: 41 + i / 8, lon: -8 - i / 100 })),
}));
const hashes = [
  '#v1=foot;HUB-w1,OSM-n2', 'v1=micro;HUB-w1', '#v1=car;A,OSM-n2,OSM-n2,x_y', `#v1=car;${Array.from({ length: 30 }, (_, i) => `OSM-n${i}`).join()}`,
  '', '#', '#v1=boat;HUB-w1', '#v1=car;', '#v1=car;ab', '#v1=car;<script>', '#v1=car;HUB-w1 ', '#v1=car;HUB-w1\n', '#v2=car;HUB-w1', '#v1=car;HUB-w1;HUB-w2', '#v1=car;Açores', '#x',
];
const typed = [
  '41.157, -8.579', ' 41.157 -8.579 ', '41,157 -8,579', '41,157; -8,579', '40, -8', '40;-8', '41.157,-8.579', '+41.1 -8.5', '41.157\u00a0-8.579',
  'https://www.google.com/maps/@41.157,-8.579,17z', 'https://www.google.com/maps?q=41.157,-8.579', 'https://www.google.com/maps/dir/?api=1&destination=41.157%2C-8.579',
  'https://www.google.com/maps/place/X/@40.1,-8.1,17z/data=!3d41.157!4d-8.579', 'https://www.google.com/maps/?q=40,-8', 'https://www.google.com/maps/search/41.157,+-8.579',
  'https://example.com/?size=40,8', 'https://maps.app.goo.gl/abc', 'https://x/%', 'HTTPS://maps.app.goo.gl/abc', 'https:41.157,-8.579',
  '38.72N, 9.14W', '38.72° N 9.14° W', 'N 38,72 O 9,14', '9.14W 38.72N', '38.72 s 9.14 e', 'N38.72S 9.14W', '38.72N 9.14N', '99N 9W',
  '38°43\'12"N 9°8\'24"W', '38° 43′ N, 9° 8′ W', '', '   ', '41.157', '91.5, 8.1', '12', '4000-123', '?!',
  'Porto', 'Rua de Santa Catarina 100, Porto', 'Évora', '1º de Maio', 'N 125', 'A1', '4000-123 Porto', 'Nordeste',
];
const input = { places, plans, resumes, routes, hashes, typed };
const list = (key, rows) => `  ${JSON.stringify(key)}: [\n${rows.map((r) => `    ${JSON.stringify(r)}`).join(',\n')}\n  ]`;
const out = answers(input);
writeFileSync(new URL('./fixtures/trips.json', import.meta.url), `{\n${[
  list('places', places), ...['plans', 'resumes', 'routes', 'hashes', 'typed'].map((k) => list(k, input[k].map((ask, i) => ({ ask, answer: out[k][i] })))),
].join(',\n')}\n}\n`);
