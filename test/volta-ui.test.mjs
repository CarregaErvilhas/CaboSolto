// volta-ui.js in a small fake DOM: the form, the trip, the app selector, marks,
// local state, geocoding and the language switch.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { makeDom } from './dom.mjs';
import { mount } from '../volta-ui.js';
import { tilesFor } from '../site/streets.js';

const START = { lat: 41.157, lon: -8.579 };
const at = (dy, dx) => [START.lat + dy / 1000, START.lon + dx / 1000];
const site = (id, dy, dx, over = {}) => ({ id, lat: at(dy, dx)[0], lon: at(dy, dx)[1], name: id, photo: true, ...over });
const list = (...places) => ({ v: 1, credit: { name: 'Somebody', url: 'https://example.org/map' }, hints: [{ pt: 'Diz o que viste', en: 'Say what you saw' }], places });
const wait = () => new Promise((r) => setTimeout(r, 0));

function start({ load, geocode = null, streets = null, wantsStreets, hash = '' } = {}) {
  const dom = makeDom();
  dom.location.hash = hash;
  const volta = mount(dom.root, {
    load: load || (async () => list(site('EDP-PRT-00001', 2, 0))),
    geocode,
    streets,
    wantsStreets,
  });
  const find = (text, at = dom.root) => dom.qa('button, a', at).find((e) => e.textContent.trim() === text);
  const submit = async () => {
    await dom.q('form').dispatch('submit', { preventDefault() {} });
    await wait();
  };
  const input = (value) => {
    const el = dom.q('#volta-from');
    el.value = value;
    return el.dispatch('input');
  };
  const pick = async (value) => {
    const s = dom.q('#volta-app');
    s.value = value;
    await s.dispatch('change');
  };
  return { ...dom, volta, find, submit, input, pick };
}

test('ui: the form plans a trip, updates the link and keeps the app and marks', async () => {
  const d = start();
  assert.ok(d.q('form'), 'the form is drawn first');
  assert.match(d.q('#volta-p').textContent, /app de mapas que escolheres/);
  await d.input('41.157, -8.579');
  await d.submit();
  assert.equal(d.location.hash, '#v1=foot;EDP-PRT-00001');
  assert.equal(d.q('.volta-stops').querySelector('.volta-stop').querySelector('h3').textContent, '1. EDP-PRT-00001');
  assert.match(d.q('.volta-progress').textContent, /^0 de 1 feitas$/);
  assert.equal(d.q('.volta-status').textContent, '');
  assert.deepEqual(JSON.parse(d.localStorage.getItem('oce.volta')).hash, 'v1=foot;EDP-PRT-00001');
  // Marks: done, undo, skipped.
  await d.find('Feita').dispatch('click');
  assert.match(d.q('.volta-progress').textContent, /^1 de 1 feitas\. Volta completa\. Obrigado!$/);
  assert.equal(d.q('.volta-status').textContent, d.q('.volta-progress').textContent);
  assert.match(d.localStorage.getItem('oce.volta'), /"EDP-PRT-00001":"done"/);
  await d.find('Repor').dispatch('click');
  assert.match(d.q('.volta-progress').textContent, /^0 de 1 feitas$/);
  await d.find('Saltar').dispatch('click');
  assert.match(d.q('.volta-progress').textContent, /^0 de 1 feitas$/);
  assert.match(d.localStorage.getItem('oce.volta'), /"EDP-PRT-00001":"skipped"/);
});

test('ui: shows every name, question, hint and credit of the list as it is, in the page\'s language', async () => {
  const file = JSON.parse(readFileSync(new URL('./fixtures/missions.json', import.meta.url), 'utf8'));
  const d = start({ load: async () => file });
  await d.input('41.157, -8.579');
  await d.submit();
  for (const lang of ['pt', 'en']) {
    d.volta.setLang(lang);
    const stops = d.qa('.volta-stop');
    assert.equal(stops.length, file.places.length);
    for (const p of file.places) {
      const name = p.name[lang] ?? p.name;
      const card = stops.find((e, i) => e.querySelector('h3').textContent === `${i + 1}. ${name}`)?.textContent;
      assert.ok(card, `${p.id} in ${lang}`);
      for (const a of p.asks || []) {
        for (const q of a.text) assert.ok(card.includes(q));
        for (const h of a.hints || []) assert.ok(card.includes(file.hints[h][lang]));
        if (a.lead) assert.ok(card.includes(file.credit.name));
      }
    }
  }
});

test('ui: the app selector changes the next-stop links and the whole-trip button', async () => {
  const d = start();
  await d.input('41.157, -8.579');
  await d.submit();
  const nav = () => d.q('.volta-stop').querySelector('.volta-row').querySelector('a');
  const whole = () => d.q('.volta-foot').querySelector('.volta-row');
  const first = () => whole().querySelector('a');
  assert.match(nav().getAttribute('href'), /^https:\/\/www\.google\.com\/maps\/dir\//);
  assert.match(first().getAttribute('href'), /^https:\/\/www\.google\.com\/maps\/dir\/\?/);
  assert.equal(first().textContent, 'Abrir tudo no Google Maps');

  await d.pick('apple');
  assert.match(nav().getAttribute('href'), /^https:\/\/maps\.apple\.com\/\?daddr=/);
  assert.match(first().getAttribute('href'), /^https:\/\/maps\.apple\.com\/\?daddr=/);
  assert.equal(first().textContent, 'Pr\u00f3xima paragem no Apple Maps');
  assert.match(whole().textContent, /S\u00f3 o Google Maps abre a volta toda/);
  assert.equal(JSON.parse(d.localStorage.getItem('oce.volta')).app, 'apple');
  assert.equal(whole().querySelectorAll('a').length, 1);

  await d.pick('waze');
  assert.match(nav().getAttribute('href'), /^https:\/\/waze\.com\/ul\?/);
  assert.match(first().getAttribute('href'), /^https:\/\/waze\.com\/ul\?/);
  assert.equal(first().textContent, 'Pr\u00f3xima paragem no Waze');

  await d.pick('osm');
  assert.match(nav().getAttribute('href'), /^https:\/\/www\.openstreetmap\.org\//);
  assert.match(first().getAttribute('href'), /^https:\/\/www\.openstreetmap\.org\//);

  await d.pick('google');
  assert.match(nav().getAttribute('href'), /^https:\/\/www\.google\.com\/maps\/dir\//);
  assert.equal(first().textContent, 'Abrir tudo no Google Maps');
});

test('ui: with no list it says so, and asks for it again the next time', async () => {
  const files = [async () => { throw new Error('down'); }, async () => ({ sites: [] }), async () => list(site('EDP-PRT-00001', 2, 0))];
  const d = start({ load: () => files.shift()() });
  for (const last of [false, false, true]) {
    await d.input('41.157, -8.579');
    await d.submit();
    assert.equal(!!d.q('.volta-stop'), last);
    assert.equal(d.q('.volta-status').textContent, last ? '' : 'N\u00e3o conseguimos carregar os postos. Tenta outra vez daqui a pouco.');
  }
});

test('ui: a shared trip restores marks whatever the order, prunes stale ids and switches language', async () => {
  const d = start({
    hash: '#v1=foot;EDP-PRT-00001,EDP-PRT-00002',
    load: async () => list(site('EDP-PRT-00001', 2, 0), site('EDP-PRT-00002', 5, 0)),
  });
  d.localStorage.setItem('oce.volta', JSON.stringify({
    app: 'google', hash: 'v1=foot;EDP-PRT-00002,EDP-PRT-00001', marks: { 'EDP-PRT-00002': 'done', 'GHOST-1': 'done' },
  }));
  await wait();
  assert.match(d.q('.volta-progress').textContent, /^1 de 2 feitas$/);
  assert.equal(d.q('.volta-stops').textContent.includes('NaN'), false);
  // Resumed from a shared link: no start, no way back, no diamond.
  assert.equal(d.q('.volta-end'), null);
  // The same trip, reordered: marks belong to the stops, not the order.
  assert.equal(d.qa('.volta-stop')[1].classList.contains('volta-past'), true);
  // Language switch redraws the trip in English.
  d.volta.setLang('en');
  assert.equal(d.q('.volta-head').querySelector('h2').textContent, 'Your trip');
  assert.match(d.q('.volta-progress').textContent, /^1 of 2 done$/);
  assert.equal(d.q('.volta-stops').textContent.includes('NaN'), false);
  // An anchor of the page is not a trip: the trip hash stays.
  d.location.hash = 'conteudo';
  await d.fireWindow('hashchange');
  assert.equal(d.location.hash, '#v1=foot;EDP-PRT-00001,EDP-PRT-00002');
  // Another trip replaces it.
  d.location.hash = 'v1=foot;EDP-PRT-00001';
  await d.fireWindow('hashchange');
  await wait();
  assert.equal(d.qa('.volta-stop').length, 1);
  assert.match(d.q('.volta-progress').textContent, /^0 of 1 done$/);
});

test('ui: geocoding a place, the location button and their errors', async () => {
  const calls = [];
  const d = start({
    geocode: async (text, lang) => { calls.push([text, lang]); return text === 'Porto' ? at(0, 0) && { lat: START.lat, lon: START.lon, name: 'Porto' } : null; },
  });
  // Coordinates do not ask Nominatim.
  await d.input('41.157, -8.579');
  await d.submit();
  assert.deepEqual(calls, []);
  await d.find('Novo jogo').dispatch('click');
  // A place name does, in the page's language.
  await d.input('Porto');
  await d.submit();
  assert.deepEqual(calls, [['Porto', 'pt']]);
  assert.ok(d.q('.volta-stop'));
  await d.find('Novo jogo').dispatch('click');
  await d.input('Nowhere');
  await d.submit();
  assert.equal(d.q('#volta-e').textContent, 'N\u00e3o encontr\u00e1mos esse s\u00edtio. Tenta outro nome, ou coordenadas.');
  assert.equal(d.q('#volta-from').getAttribute('aria-invalid'), 'true');

  // Location: error clears the start and says so; success sets it.
  d.geolocation.next = 'error';
  await d.find('Usar a minha localiza\u00e7\u00e3o').dispatch('click');
  assert.equal(d.q('#volta-e').textContent, 'N\u00e3o conseguimos saber onde est\u00e1s. Escreve o s\u00edtio em vez disso.');
  d.geolocation.next = 'ok';
  await d.find('Usar a minha localiza\u00e7\u00e3o').dispatch('click');
  assert.equal(d.q('.volta-ok').textContent, 'Sais de onde est\u00e1s.');
  await d.submit();
  assert.ok(d.q('.volta-stop'));
});

test('a stop shows in colour what it needs, with a key, and has a button for each thing', async () => {
  const ask = (id) => ({ id, text: ['?'] });
  const { q, qa, find } = start({
    hash: '#v1=foot;PPP,AAA,BBB,NNN',
    load: async () => list(site('PPP', 2, 0), site('AAA', 4, 0, { photo: undefined, asks: [ask('AAA')] }), site('BBB', 6, 0, { asks: [ask('BBB')] }), site('NNN', 8, 0, { photo: undefined })),
  });
  await wait();
  assert.deepEqual(qa('.volta-mark').map((e) => /volta-is-(\w+)/.exec(e.className || e.getAttribute('class'))?.[1]), ['photo', 'answer', 'both', undefined]);
  assert.equal(qa('li', q('.volta-legend')).length, 3);
  assert.ok(find('Enviar foto') && find('Responder'));
});

test('the app and the site use the same colours', () => {
  const read = (f) => readFileSync(new URL(`../${f}`, import.meta.url), 'utf8');
  const css = read('volta.css');
  const app = read('android/app/src/main/kotlin/com/ocarroeletrico/cabosolto/Theme.kt');
  for (const [a, b] of [['photo', 'photo'], ['on-photo', 'onPhoto'], ['answer', 'answer'], ['on-answer', 'onAnswer']]) {
    const hex = new RegExp(`--v-${a}: #(\\w{6});`).exec(css)[1];
    assert.equal(new RegExp(`val ${b} = Color\\(0xFF(\\w{6})\\)`).exec(app)[1].toUpperCase(), hex.toUpperCase(), a);
  }
});

const GROUND = { water: [], rivers: [], green: [], roads: [[], [], [[[0.4761, 0.3748, 0.4762, 0.3749]]]], places: [] };

test('the trip is drawn on the streets when they come, asked for once, with their credit', async () => {
  const asked = [];
  const d = start({ streets: async (view) => { asked.push(view); return GROUND; } });
  assert.match(d.q('#volta-p').textContent, /quadrados com cerca de 15 km/);
  await d.input('41.157, -8.579');
  await d.submit();
  await wait();
  assert.equal(asked.length, 1);
  // The whole trip is in the view, the start too.
  const x = (START.lon + 180) / 360;
  assert.ok(asked[0].x0 < x && asked[0].x1 > x);
  assert.ok(d.q('.volta-ground') && d.q('.volta-street') && d.q('.volta-route'));
  assert.deepEqual(d.qa('a', d.q('.volta-sketch')).map((a) => a.getAttribute('href')), ['https://www.openstreetmap.org/copyright', 'https://protomaps.com']);
  // A mark, another app or another language draws it again: the streets are here.
  const land = d.q('.volta-ground');
  await d.find('Feita').dispatch('click');
  await d.pick('waze');
  d.volta.setLang('en');
  await wait();
  assert.equal(asked.length, 1);
  assert.match(d.q('.volta-sketch').textContent, /straight/);
  assert.equal(d.q('.volta-ground'), land);
});

test('the room around the trip never chooses the blocks: a start by an edge asks for the same', async () => {
  // In blocks of 2 ** 11 across the world: a stop, and two starts in its block,
  // the second so close to the edge that the margin of the map goes over it.
  const place = (x, y) => ({ lon: (x / 2048) * 360 - 180, lat: (Math.atan(Math.sinh(Math.PI * (1 - (2 * y) / 2048))) * 180) / Math.PI });
  const stop = place(976.97, 768.5);
  const views = [];
  for (const x of [976.975, 976.998]) {
    const from = place(x, 768.5);
    const d = start({ load: async () => list({ id: 'EDP-PRT-00001', name: 'A', photo: true, ...stop }), streets: async (view) => { views.push(view); return null; } });
    await d.input(`${from.lat.toFixed(6)}, ${from.lon.toFixed(6)}`);
    await d.submit();
  }
  assert.equal(views.length, 2);
  assert.deepEqual(tilesFor(views[1].trip), tilesFor(views[0].trip));
  assert.notDeepEqual(tilesFor(views[1]), tilesFor(views[0]), 'the margin does cross the edge');
});

test('without the streets the sketch stays, and they are tried again back online', async () => {
  let offline = true;
  let asked = 0;
  const d = start({ streets: async () => { asked++; if (offline) throw new TypeError('offline'); return GROUND; } });
  await d.input('41.157, -8.579');
  await d.submit();
  await wait();
  assert.ok(d.q('.volta-route') && !d.q('.volta-ground') && !d.qa('a', d.q('.volta-sketch')).length);
  await d.find('Feita').dispatch('click');
  assert.equal(asked, 1);
  offline = false;
  await d.fireWindow('online');
  await wait();
  assert.equal(asked, 2);
  assert.ok(d.q('.volta-ground'));
  // A site that brings none says nothing of them.
  const plain = start();
  assert.doesNotMatch(plain.q('#volta-p').textContent, /15 km/);
});

test('streets that come after the trip is gone are not drawn', async () => {
  let come;
  const d = start({ streets: () => new Promise((r) => { come = r; }) });
  await d.input('41.157, -8.579');
  await d.submit();
  await d.find('Novo jogo').dispatch('click');
  come(GROUND);
  await wait();
  assert.ok(d.q('form') && !d.q('.volta-ground'));
});

test('streets that come after a change of language are drawn on the new page', async () => {
  let come;
  let asked = 0;
  const d = start({ streets: () => { asked++; return new Promise((r) => { come = r; }); } });
  await d.input('41.157, -8.579');
  await d.submit();
  d.volta.setLang('en');
  assert.ok(!d.q('.volta-ground'));
  come(GROUND);
  await wait();
  assert.equal(asked, 1);
  assert.ok(d.q('.volta-ground'));
});

test('back online while the streets are still failing: tried once more, not for ever', async () => {
  const fails = [];
  const d = start({ streets: () => new Promise((_, no) => { fails.push(no); }) });
  await d.input('41.157, -8.579');
  await d.submit();
  await d.fireWindow('online');
  assert.equal(fails.length, 1);
  fails[0](new TypeError('offline'));
  await wait();
  assert.equal(fails.length, 2);
  fails[1](new TypeError('offline'));
  await wait();
  assert.equal(fails.length, 2);
  assert.ok(d.q('.volta-route') && !d.q('.volta-ground'));
});

test('where the streets are not wanted, they are not asked for, promised or credited', async () => {
  let asked = 0;
  const d = start({ streets: async () => { asked++; return GROUND; }, wantsStreets: () => false });
  assert.doesNotMatch(d.q('#volta-p').textContent, /15 km/);
  await d.input('41.157, -8.579');
  await d.submit();
  // Not even before the first answer could come.
  assert.equal(d.qa('a', d.q('.volta-sketch')).length, 0);
  await wait();
  assert.equal(asked, 0);
  assert.ok(d.q('.volta-route') && !d.q('.volta-ground'));
});

test('the same trip again, after the streets failed, asks for them again', async () => {
  let asked = 0;
  const d = start({ streets: async () => { if (!asked++) throw new Error('HTTP 503'); return GROUND; } });
  await d.input('41.157, -8.579');
  await d.submit();
  await wait();
  assert.ok(!d.q('.volta-ground'));
  await d.find('Novo jogo').dispatch('click');
  await d.input('41.157, -8.579');
  await d.submit();
  await wait();
  assert.equal(asked, 2);
  assert.ok(d.q('.volta-ground'));
});
