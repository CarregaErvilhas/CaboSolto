import test from 'node:test';
import assert from 'node:assert/strict';
import { readPoint } from '../volta-ui.js';
import { readFileSync } from 'node:fs';
import { LIMITS, decodeTrip, encodeTrip, goLinks, kmBetween, plan, readMissions, resume, routeLinks, sendLinks, textIn, tripAnswer } from '../volta.js';

const fixture = (name) => JSON.parse(readFileSync(new URL(`./fixtures/${name}`, import.meta.url), 'utf8'));

const START = { lat: 41.157, lon: -8.579 };
// Around the start: dy and dx in thousandths of a degree (about 111 and 84 m).
const at = (dy, dx) => [START.lat + dy / 1000, START.lon + dx / 1000];
const site = (id, dy, dx, over = {}) => ({ id, lat: at(dy, dx)[0], lon: at(dy, dx)[1], name: id, photo: true, ...over });
const ask = (id, over = {}) => ({ id, text: ['Aceita cartao?'], ...over });
const file = (...places) => ({ v: 1, credit: { name: 'Somebody', url: 'https://example.org/map' }, hints: [{ pt: 'Diz', en: 'Say' }, { pt: 'Diz', en: 'Tell' }], places });
const places = (...sites) => readMissions(file(...sites));

// The fixture has what the old rules here left out or changed: a name that looks
// like a code, one that is the town, two places metres apart, questions marked as
// empty or only for customers. The Android app and the MCP servers read it too.
test('the list goes through as it is: every place, name and text, and no other', () => {
  const list = fixture('missions.json');
  const got = readMissions(list);
  assert.deepEqual(got.map((p) => [p.id, p.lat, p.lon, p.name, p.photo, p.maybe]), list.places.map((p) => [p.id, p.lat, p.lon, p.name, !!p.photo, !!p.maybe]));
  assert.deepEqual(got.map((p) => p.asks), list.places.map((p) => (p.asks || []).map((a) => ({
    id: a.id, text: a.text, hints: (a.hints || []).map((i) => list.hints[i]), credit: a.lead ? list.credit : null,
  }))));
  const start = list.places[0];
  const trip = plan(got, { start, mode: 'car', minutes: 480 });
  assert.deepEqual(trip.stops.map((p) => p.id).sort(), list.places.map((p) => p.id).sort());
  for (const lang of ['pt', 'en']) {
    const said = new Map(tripAnswer(trip, { start, mode: 'car', lang, page: 'https://x/' }).stops.map((p) => [p.id, p]));
    for (const p of list.places) {
      assert.equal(said.get(p.id).name, p.name[lang] ?? p.name);
      assert.deepEqual((said.get(p.id).questions || []).map((q) => q.text), (p.asks || []).map((a) => a.text));
    }
  }
});

test('readMissions: another version, or something else, is refused', () => {
  const good = site('EDP-PRT-00001', 0, 0);
  for (const bad of [null, {}, { sites: [] }, { ...file(good), v: 2 }, { v: 1 }, file(null), file({ ...good, lat: null }), file({ ...good, name: '' }), file({ ...good, name: { pt: 'Posto' } }), file({ ...good, id: 7 }),
    file({ ...good, asks: [{ id: 'A' }] }), file({ ...good, asks: [ask('A', { text: [] })] }), file({ ...good, asks: [ask('A', { hints: [9] })] }),
    { ...file(good), hints: [{ pt: 'Diz' }] }, { ...file(good), hints: {} },
    { ...file({ ...good, asks: [ask('A', { lead: true })] }), credit: undefined }]) {
    assert.throws(() => readMissions(bad), TypeError);
  }
  assert.deepEqual(readMissions({ v: 1, places: [] }), []);
});

test('plan: stays inside the time and the distance, both ways counted', () => {
  const all = places(...Array.from({ length: 80 }, (_, i) => site(`EDP-PRT-${i}`, (i % 9) * 3 - 12, Math.floor(i / 9) * 4 - 16)));
  for (const mode of ['foot', 'micro', 'car']) {
    for (const limit of [{ minutes: 30 }, { minutes: 90 }, { km: 3 }, { minutes: 120, km: 2 }]) {
      const t = plan(all, { start: START, mode, ...limit });
      assert.ok(t.stops.length > 0, JSON.stringify({ mode, limit }));
      assert.ok(t.stops.length <= LIMITS.stops);
      assert.ok(t.minutes <= (limit.minutes ?? Infinity) && t.km <= (limit.km ?? Infinity));
      const km = t.stops.reduce((n, s) => n + s.legKm, t.backKm);
      const min = t.stops.reduce((n, s) => n + s.legMinutes + s.stopMinutes, t.backMinutes);
      assert.ok(Math.abs(km - t.km) < 1e-6 && Math.abs(min - t.minutes) < 1e-6);
      assert.equal(new Set(t.stops.map((s) => s.id)).size, t.stops.length);
    }
  }
});

test('plan: the same input gives the same trip, whatever the order of the places', () => {
  const all = places(...Array.from({ length: 40 }, (_, i) => site(`EDP-PRT-${i}`, (i * 7) % 23 - 11, (i * 5) % 19 - 9)));
  const ids = (list) => plan(list, { start: START, mode: 'foot', minutes: 90 }).stops.map((s) => s.id);
  assert.deepEqual(ids(all), ids([...all].reverse()));
});

test('plan: a question on the way is taken before a plain photo as far', () => {
  const list = places(site('EDP-PRT-00001', 5, 0), site('EDP-PRT-00002', -5, 0, { asks: [ask('EDP-PRT-00002')] }));
  assert.equal(plan(list, { start: START, mode: 'foot', minutes: 60, stops: 1 }).stops[0].id, 'EDP-PRT-00002');
});

test('plan: skipped places stay out; nothing near gives an empty trip', () => {
  const list = places(site('EDP-PRT-00001', 2, 0), site('EDP-PRT-00002', 900, 0));
  assert.deepEqual(plan(list, { start: START, mode: 'foot', minutes: 60 }).stops.map((s) => s.id), ['EDP-PRT-00001']);
  const none = plan(list, { start: START, mode: 'foot', minutes: 60, skip: ['EDP-PRT-00001'] });
  assert.deepEqual([none.stops, none.km, none.minutes, none.backKm], [[], 0, 0, 0]);
});

test('plan: refuses what it cannot plan', () => {
  for (const bad of [
    { start: START, mode: 'boat', minutes: 60 }, { start: START, mode: 'constructor', minutes: 60 },
    { start: { lat: NaN, lon: 0 }, mode: 'car', minutes: 60 },
    { start: START, mode: 'car' }, { start: START, mode: 'car', minutes: 5 }, { start: START, mode: 'car', km: 9999 },
    { start: START, mode: 'car', minutes: NaN },
  ]) assert.throws(() => plan([], bad), RangeError);
});

test('routeLinks: splits at the limit, each part leaving from where the last ended', () => {
  const stops = Array.from({ length: 12 }, (_, i) => ({ lat: 41 + i / 100, lon: -8 }));
  const parts = (n) => routeLinks(START, stops, 'car', n).map((u) => new URL(u).searchParams);
  const nine = parts(9);
  assert.equal(nine.length, 2);
  assert.equal(nine[0].get('origin'), null);
  assert.equal(nine[0].get('waypoints').split('|').length, 9);
  assert.equal(nine[1].get('origin'), nine[0].get('destination'));
  assert.equal(nine[1].get('destination'), '41.157,-8.579');
  assert.ok(parts(3).every((q) => (q.get('waypoints') || '').split('|').length <= 3));
  assert.equal(routeLinks(START, stops.slice(0, 1), 'foot')[0].includes('travelmode=walking'), true);
});

test('links: a location and a station go to their own pages, answers to the question', () => {
  const hub = sendLinks({ id: 'HUB-w1', asks: [{ id: 'EDP-PRT-00009' }] }, 'pt');
  assert.equal(hub.photo, 'https://olhaoposto.ocarroeletrico.com/enviar?local=HUB-w1');
  assert.equal(hub.page, 'https://olhaoposto.ocarroeletrico.com/locais/HUB-w1');
  assert.deepEqual(hub.answers, ['https://olhaoposto.ocarroeletrico.com/postos/EDP-PRT-00009#por-confirmar']);
  const station = sendLinks({ id: 'EDP-PRT-00009', asks: [] }, 'en');
  assert.equal(station.photo, 'https://olhaoposto.ocarroeletrico.com/en/upload?posto=EDP-PRT-00009');
  assert.ok(goLinks(START, 'foot').google.endsWith('destination=41.157%2C-8.579&travelmode=walking'));
  assert.ok(goLinks(START, 'micro').google.endsWith('destination=41.157%2C-8.579&travelmode=bicycling'));
  assert.ok(goLinks(START, 'car').google.endsWith('destination=41.157%2C-8.579&travelmode=driving'));
  assert.ok(goLinks(START, 'foot').apple.endsWith('dirflg=w'));
  assert.ok(goLinks(START, 'micro').apple.endsWith('dirflg=b'));
  assert.ok(goLinks(START, 'car').apple.endsWith('dirflg=d'));
});

test('links: the same addresses as the Android app', () => {
  for (const [id, by] of Object.entries(fixture('links.json'))) {
    for (const lang of ['pt', 'en']) {
      const { page, photo } = sendLinks({ id, asks: [] }, lang);
      assert.deepEqual({ page, photo }, by[lang]);
    }
  }
});

test('the share link carries the stops and not the start', () => {
  const hash = encodeTrip('foot', [{ id: 'HUB-w1' }, { id: 'OSM-n2' }]);
  assert.equal(hash, 'v1=foot;HUB-w1,OSM-n2');
  assert.deepEqual(decodeTrip('#' + hash), { mode: 'foot', ids: ['HUB-w1', 'OSM-n2'] });
  assert.deepEqual(decodeTrip('#v1=micro;HUB-w1'), { mode: 'micro', ids: ['HUB-w1'] });
  for (const bad of ['', null, '#v1=boat;HUB-w1', '#v1=car;', '#v1=car;<script>', '#x']) assert.equal(decodeTrip(bad), null);
  for (const [mode, stops] of [
    ['boat', [{ id: 'HUB-w1' }]], ['car', []], ['car', [{ id: 'x' }]], ['car', [{ id: '<b>' }]],
    ['car', Array.from({ length: LIMITS.stops + 1 }, (_, i) => ({ id: `EDP-PRT-${i}` }))],
  ]) assert.throws(() => encodeTrip(mode, stops), RangeError);
});

test('kmBetween: Porto to Lisbon', () => {
  assert.ok(Math.abs(kmBetween({ lat: 41.1496, lon: -8.611 }, { lat: 38.7223, lon: -9.1393 }) - 274) < 2);
});

test('resume: the stops still open, in order, without a start', () => {
  const list = places(site('EDP-PRT-00001', 2, 0), site('EDP-PRT-00002', 5, 0));
  const t = resume(list, { ids: ['EDP-PRT-00002', 'EDP-PRT-00777', 'EDP-PRT-00001'], mode: 'foot' });
  assert.deepEqual(t.stops.map((s) => s.id), ['EDP-PRT-00002', 'EDP-PRT-00001']);
  assert.equal(t.gone, 1);
  assert.equal(t.stops[0].legKm, null);
  assert.ok(t.stops[1].legKm > 0.3);
  assert.deepEqual([t.km, t.minutes, t.backKm, t.backMinutes], [null, null, null, null]);
  assert.equal(new URL(routeLinks(null, t.stops, 'foot')[0]).searchParams.get('destination'), `${list[0].lat},${list[0].lon}`);
  for (const mode of ['boat', 'constructor', null]) assert.throws(() => resume(list, { ids: ['EDP-PRT-00001'], mode }), RangeError);
});

test('readPoint: decimals, decimal commas and Google Maps links, never a name', () => {
  const p = { lat: 41.157, lon: -8.579 };
  for (const s of ['41.157, -8.579', '41.157 -8.579', '41,157 -8,579', '41,157; -8,579',
    'https://www.google.com/maps/@41.157,-8.579,17z', 'https://www.google.com/maps?q=41.157,-8.579',
    'https://www.google.com/maps/dir/?api=1&destination=41.157%2C-8.579',
    'https://www.google.com/maps/place/X/@40.1,-8.1,17z/data=!3d41.157!4d-8.579']) assert.deepEqual(readPoint(s), p, s);
  for (const s of ['https://www.google.com/maps/?q=40,-8', 'https://www.google.com/maps/@40,-8,12z', '40, -8', goLinks({ lat: 40, lon: -8 }, 'foot').google]) assert.deepEqual(readPoint(s), { lat: 40, lon: -8 }, s);
  assert.deepEqual(readPoint(goLinks({ lat: 40, lon: -8.5 }, 'car').google), { lat: 40, lon: -8.5 });
  for (const s of ['https://example.com/?size=40,8', 'https://example.com/?size=40,8.5', '', 'Porto', '41.157', '91.5, 8.1', 'https://maps.app.goo.gl/abc', 'https://x/%']) assert.equal(readPoint(s), null, s);
});

test('tripAnswer: what each stop needs, where to send it, and the credit of a lead', () => {
  const list = places(site('EDP-PRT-00001', 2, 0), site('CNF-1', 4, 0, { photo: undefined, maybe: true, asks: [ask('CNF-1', { lead: true })] }));
  const opts = { start: START, mode: 'foot' };
  const a = tripAnswer(plan(list, { ...opts, minutes: 60 }), { ...opts, lang: 'en', page: 'https://x/trip' });
  const [photo, lead] = [a.stops.find((s) => s.id === 'EDP-PRT-00001'), a.stops.find((s) => s.id === 'CNF-1')];
  assert.deepEqual(photo.needs, ['photo']);
  assert.ok(photo.send_photo.endsWith('/en/upload?posto=EDP-PRT-00001') && !photo.questions);
  assert.deepEqual(lead.needs, ['answer']);
  assert.equal(lead.may_have_no_charger, true);
  assert.deepEqual(lead.questions[0].credit, { name: 'Somebody', url: 'https://example.org/map' });
  assert.deepEqual(decodeTrip(new URL(a.trip_page).hash).ids, a.stops.map((s) => s.id));
  const none = tripAnswer(plan([], { ...opts, minutes: 60 }), { ...opts, page: 'https://x/trip' });
  assert.deepEqual([none.stops, none.trip_page, none.google_maps], [[], undefined, undefined]);
});

test('tripAnswer: what to tell whoever answers, once for the whole trip, in the language asked for', () => {
  const list = places(site('EDP-PRT-00001', 0, 0, { asks: [ask('EDP-PRT-00001', { hints: [0] })] }), site('EDP-PRT-00002', 5, 0, { asks: [ask('EDP-PRT-00002', { hints: [0, 1] })] }));
  const opts = { start: START, mode: 'car' };
  const told = (lang) => tripAnswer(plan(list, { ...opts, minutes: 240 }), { ...opts, lang, page: 'https://x.example/' }).when_answering;
  assert.deepEqual([told('en'), told('pt')], [['Say', 'Tell'], ['Diz']]);
  assert.equal(tripAnswer(plan(places(site('EDP-PRT-00001', 0, 0)), { ...opts, minutes: 60 }), { ...opts, page: 'https://x/' }).when_answering, undefined);
  assert.deepEqual([textIn('X', 'en'), textIn({ pt: 'A', en: 'B' }, 'en'), textIn({ pt: 'A', en: 'B' }, 'fr')], ['X', 'B', 'A']);
});
