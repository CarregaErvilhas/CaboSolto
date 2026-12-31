// "Volta", the page: a form, then the trip stop by stop. Shared by Postos PT
// and olh'o'posto; the engine is volta.js. Each site brings its own frame:
//
//   import { mount } from './volta-ui.js';
//   const volta = mount(document.getElementById('volta'), { lang: 'pt' });
//   volta.setLang('en');
//
// Options: lang ('pt' or 'en'); geocode, an async (text, lang) => {lat, lon,
// name} or null for sites that can look a place up; streets, an async view =>
// what to draw under the trip (site/streets.js; view.trip is all it may ask by),
// or null for just the sketch;
// wantsStreets, whether to ask for them now; load, to bring the list from
// elsewhere (tests).
//
// The start stays in memory: it is never stored, sent or put in the link. Whoever
// brings the streets asks for them by area, never by position. The
// stops are in the address (#v1=...), what is done in localStorage. Strict
// CSP: no inline styles, no HTML strings. ASCII, like the rest of the kit.
import {
  MISSIONS_URL, decodeTrip, encodeTrip, goLinks, plan, readMissions, resume, routeLinks, sendLinks, textIn,
} from './volta.js';

const T = {
  pt: {
    start: 'De onde sais?', here: 'Usar a minha localiza\u00e7\u00e3o', locating: '\u00c0 procura da tua localiza\u00e7\u00e3o\u2026', hereOk: 'Sais de onde est\u00e1s.',
    or: 'Ou escreve coordenadas, ou cola uma liga\u00e7\u00e3o do Google Maps', orPlace: 'Ou escreve uma terra, uma morada ou coordenadas',
    private: 'O ponto de partida fica no teu telem\u00f3vel: n\u00e3o o guardamos nem vai na liga\u00e7\u00e3o que partilhares. S\u00f3 a app de mapas que escolheres o recebe, se abrires l\u00e1 a volta toda ou o caminho de volta.',
    privateArea: 'Para desenhar as ruas, o nosso servidor s\u00f3 fica a saber a zona, em quadrados com cerca de 15 km ou mais.',
    privateGeo: 'A tua localiza\u00e7\u00e3o fica no teu telem\u00f3vel. S\u00f3 a app de mapas que escolheres a recebe, se abrires l\u00e1 a volta toda ou o caminho de volta. Se escreveres uma terra ou morada, \u00e9 o OpenStreetMap que a procura.',
    how: 'Como vais?', foot: 'A p\u00e9', micro: 'Micro mobilidade', car: 'Motorizado', time: 'Quanto tempo tens?', km: 'M\u00e1ximo de quil\u00f3metros',
    go: 'Jogar', limit: 'Limitar os quil\u00f3metros', planning: 'A preparar\u2026',
    eStart: 'Diz de onde sais: usa a tua localiza\u00e7\u00e3o ou escreve um s\u00edtio.', eFound: 'N\u00e3o encontr\u00e1mos esse s\u00edtio. Tenta outro nome, ou coordenadas.',
    ePoint: 'Aqui s\u00f3 d\u00e1 com coordenadas, como 41.157, -8.579, ou com uma liga\u00e7\u00e3o do Google Maps que as tenha.',
    eGeo: 'N\u00e3o conseguimos saber onde est\u00e1s. Escreve o s\u00edtio em vez disso.', eKm: 'Escreve um n\u00famero entre 1 e 300.',
    eLoad: 'N\u00e3o conseguimos carregar os postos. Tenta outra vez daqui a pouco.',
    none: 'N\u00e3o h\u00e1 nada por fotografar ou confirmar que caiba nesse tempo. Tenta mais tempo, ou outro ponto de partida.',
    title: 'A tua volta', stops1: '1 paragem', stopsN: '{n} paragens', sum: '{s}, cerca de {km} km e {t}, com a volta ao ponto de partida.',
    approx: 'Dist\u00e2ncias e tempos aproximados.', safe: 'Se conduzires, estaciona antes de pegares no telem\u00f3vel.',
    progress: '{n} de {m} feitas', allDone: 'Volta completa. Obrigado!', gone1: 'Uma das paragens j\u00e1 n\u00e3o precisa de nada.', goneN: '{n} das paragens j\u00e1 n\u00e3o precisam de nada.',
    whole: 'Abrir tudo no Google Maps', wholeN: 'Google Maps, parte {i} de {n}', back: 'Voltar \u00e0 partida no Google Maps', wholeNote: 'Se abrir no browser em vez da app, o Google Maps s\u00f3 mostra tr\u00eas paragens.',
    share: 'Partilhar', shareTitle: 'Cabo Solto \u2014 Ca\u00e7a aos Postos #ca\u00e7aaospostos', copied: 'Liga\u00e7\u00e3o copiada.', copyFail: 'Copia a liga\u00e7\u00e3o da barra de endere\u00e7o.', again: 'Novo jogo',
    map: 'Mapa da volta: a lista abaixo tem as mesmas paragens.', straight: 'As linhas entre paragens s\u00e3o a direito, n\u00e3o pelas ruas.', mapBy: 'Mapa:', startMark: 'Partida', openWith: 'Abrir o caminho com',
    nextIn: 'Pr\u00f3xima paragem no {app}', backIn: 'Voltar \u00e0 partida no {app}', openIn: 'Abrir no {app}',
    wholeOnly: 'S\u00f3 o Google Maps abre a volta toda com todas as paragens; as outras apps abrem uma paragem de cada vez.',
    next: 'A seguir', done: 'Feita', skipped: 'Saltada', photo: 'Falta uma foto', ask: 'Falta uma resposta', both: 'Faltam uma foto e uma resposta', end: 'De volta \u00e0 partida', maybe: 'Pode n\u00e3o haver aqui nenhum posto.',
    leg: '{km} km, {t}', says: 'O que falta saber', by: 'Nota de', on: 'no mapa Ca\u00e7a aos Postos', osmNote: 'Nota no OpenStreetMap',
    nav: 'Ir', send: 'Enviar foto', answer: 'Responder', page: 'Ver a p\u00e1gina', mark: 'Feita', skip: 'Saltar', undo: 'Repor', more: 'Op\u00e7\u00f5es', legend: 'Legenda', keys: ['Falta foto', 'Falta resposta', 'Faltam as duas'], of: '{a}: {b}',
    min: '{n} min', h: '{h} h', hm: '{h} h {m}',
  },
  en: {
    start: 'Where do you start?', here: 'Use my location', locating: 'Looking for your location\u2026', hereOk: 'You start from where you are.',
    or: 'Or type coordinates, or paste a Google Maps link', orPlace: 'Or type a town, an address or coordinates',
    private: 'Your starting point stays on your phone: we do not store it and it is not in the link you share. Only the maps app you choose gets it, if you open the whole trip or the way back there.',
    privateArea: 'To draw the streets, our server only learns the area, in squares about 15 km wide or more.',
    privateGeo: 'Your location stays on your phone. Only the maps app you choose gets it, if you open the whole trip or the way back there. If you type a town or address, OpenStreetMap looks it up.',
    how: 'How are you going?', foot: 'On foot', micro: 'Micro mobility', car: 'Motorised', time: 'How long have you got?', km: 'Maximum kilometres',
    go: 'Play', limit: 'Limit the kilometres', planning: 'Preparing\u2026',
    eStart: 'Say where you start: use your location or type a place.', eFound: 'We could not find that place. Try another name, or coordinates.',
    ePoint: 'This only takes coordinates, such as 41.157, -8.579, or a Google Maps link that has them.',
    eGeo: 'We could not tell where you are. Type the place instead.', eKm: 'Type a number between 1 and 300.',
    eLoad: 'We could not load the stations. Try again in a little while.',
    none: 'There is nothing to photograph or check that fits in that time. Try longer, or another starting point.',
    title: 'Your trip', stops1: '1 stop', stopsN: '{n} stops', sum: '{s}, about {km} km and {t}, back to where you started.',
    approx: 'Distances and times are approximate.', safe: 'If you drive, park before you pick up your phone.',
    progress: '{n} of {m} done', allDone: 'Trip complete. Thank you!', gone1: 'One of the stops no longer needs anything.', goneN: '{n} of the stops no longer need anything.',
    whole: 'Open it all in Google Maps', wholeN: 'Google Maps, part {i} of {n}', back: 'Back to the start in Google Maps', wholeNote: 'If it opens in the browser rather than the app, Google Maps only shows three stops.',
    share: 'Share', shareTitle: 'Cabo Solto \u2014 Ca\u00e7a aos Postos #ca\u00e7aaospostos', copied: 'Link copied.', copyFail: 'Copy the link from the address bar.', again: 'New game',
    map: 'Map of the trip: the list below has the same stops.', straight: 'The lines between stops are straight, not along the streets.', mapBy: 'Map:', startMark: 'Start', openWith: 'Open directions with',
    nextIn: 'Next stop in {app}', backIn: 'Back to the start in {app}', openIn: 'Open in {app}',
    wholeOnly: 'Only Google Maps opens the whole trip with every stop; other apps open one stop at a time.',
    next: 'Next', done: 'Done', skipped: 'Skipped', photo: 'Needs a photo', ask: 'Needs an answer', both: 'Needs a photo and an answer', end: 'Back to the start', maybe: 'There may be no charger here.',
    leg: '{km} km, {t}', says: 'What we need to know', by: 'Note by', on: 'on the Ca\u00e7a aos Postos map', osmNote: 'Note on OpenStreetMap',
    nav: 'Go', send: 'Send a photo', answer: 'Answer', page: 'See the page', mark: 'Done', skip: 'Skip', undo: 'Undo', more: 'Options', legend: 'Key', keys: ['Needs a photo', 'Needs an answer', 'Needs both'], of: '{a}: {b}',
    min: '{n} min', h: '{h} h', hm: '{h} h {m}',
  },
};
const APPS = { google: 'Google Maps', apple: 'Apple Maps', waze: 'Waze', osm: 'OpenStreetMap' };
const TIMES = [30, 60, 120, 240];
const STORE = 'oce.volta';
const SVG = 'http://www.w3.org/2000/svg';

const fill = (s, v) => s.replace(/\{(\w+)\}/g, (_, k) => v[k]);

// "41.157, -8.579", "41,157 -8,579", or a Google Maps link that has them.
export function readPoint(text) {
  const s = String(text).trim();
  const n = '([+-]?\\d{1,3}[.]\\d+)';
  const link = /^https?:\/\//i.test(s);
  let decoded = s;
  if (link) { try { decoded = decodeURIComponent(s); } catch { return null; } }
  const m = link
    ? new RegExp(`!3d${n}!4d${n}`).exec(decoded) || new RegExp(`[@=/]${n},\\s*\\+?${n}`).exec(decoded)
      // Whole degrees only where they can't be anything else.
      || /(?:@|[?&](?:q|query|ll|origin|destination|saddr|daddr)=)([+-]?\d{1,3}(?:\.\d+)?),\s*\+?(-?\d{1,3}(?:\.\d+)?)(?=$|[&,#])/.exec(decoded)
    : /^([+-]?\d{1,3}(?:\.\d+)?)\s*[,; ]\s*([+-]?\d{1,3}(?:\.\d+)?)$/.exec(s) || /^([+-]?\d{1,3},\d+)\s*[; ]\s*([+-]?\d{1,3},\d+)$/.exec(s);
  if (!m) return null;
  const [lat, lon] = [m[1], m[2]].map((x) => Number(x.replace(',', '.')));
  return Math.abs(lat) <= 90 && Math.abs(lon) <= 180 ? { lat, lon } : null;
}

async function download() {
  const res = await fetch(MISSIONS_URL, { credentials: 'omit', signal: AbortSignal.timeout(20000) });
  if (!res.ok) throw new Error(`${MISSIONS_URL}: HTTP ${res.status}`);
  return res.json();
}

function readStore() {
  try { return JSON.parse(localStorage.getItem(STORE)) || {}; } catch { return {}; }
}
function writeStore(value) {
  try { localStorage.setItem(STORE, JSON.stringify(value)); } catch { /* private mode: kept until the page closes */ }
}

export function mount(root, {
  lang = 'pt', geocode = null, streets = null, wantsStreets = () => true, load = download,
} = {}) {
  let t = T[lang] || T.pt;
  let code = T[lang] ? lang : 'pt';
  const saved = readStore();
  let app = Object.hasOwn(APPS, saved.app) ? saved.app : 'google';
  let start = null;       // { lat, lon }, memory only
  let here = false;       // start came from the phone's location
  let trip = null;        // { mode, stops, gone, km, minutes }
  let marks = {};         // stop id -> 'done' | 'skipped'
  let data = null;        // the places, once loaded
  let loading = null;     // the download in flight, shared
  let waiting = null;     // the location asked for, until it comes or fails
  let release = null;     // stops waiting for it
  let run = 0;            // the newest search or location request wins
  let ground = null;      // { key, base, coming, failed, again }: the streets of the view on the page
  const form = { mode: 'foot', minutes: 60, km: '', text: '' };

  const el = (tag, attrs, ...kids) => {
    const e = document.createElement(tag);
    for (const [k, v] of Object.entries(attrs || {})) {
      if (v === null || v === undefined || v === false) continue;
      if (k.startsWith('on')) e.addEventListener(k.slice(2), v);
      else e.setAttribute(k, v === true ? '' : v);
    }
    e.append(...kids.flat(Infinity).filter((x) => x !== null && x !== undefined && x !== false));
    return e;
  };
  const svg = (tag, attrs, ...kids) => {
    const e = document.createElementNS(SVG, tag);
    for (const [k, v] of Object.entries(attrs)) e.setAttribute(k, v);
    e.append(...kids);
    return e;
  };
  const num = (x) => x.toLocaleString(code === 'en' ? 'en-GB' : 'pt-PT', { maximumFractionDigits: x < 10 ? 1 : 0 });
  const span = (m) => {
    const n = Math.max(1, Math.round(m));
    if (n < 60) return fill(t.min, { n });
    const [h, r] = [Math.floor(n / 60), n % 60];
    return r ? fill(t.hm, { h, m: String(r).padStart(2, '0') }) : fill(t.h, { h });
  };
  const out = (href, text, cls, label) => el('a', { class: `volta-btn${cls || ''}`, href, target: '_blank', rel: 'noopener', 'aria-label': label }, text);
  const places = async () => {
    if (data) return data;
    loading ??= load().then((file) => { data = readMissions(file); return data; }).finally(() => { loading = null; });
    return loading;
  };

  const status = el('p', { class: 'volta-status', role: 'status' });
  const body = el('div', { class: 'volta-body' });
  root.classList.add('volta');
  root.replaceChildren(body, status);
  const say = (text) => { status.textContent = text; };

  // ---- the form
  function drawForm() {
    release?.(); // a location the old form was waiting for
    const error = el('p', { class: 'volta-error', id: 'volta-e', role: 'alert' });
    const kmError = el('p', { class: 'volta-error', id: 'volta-ek', role: 'alert' });
    const ok = el('p', { class: 'volta-ok' }, here && start ? t.hereOk : '');
    const place = el('input', {
      type: 'text', id: 'volta-from', name: 'from', value: form.text, autocomplete: 'off', autocapitalize: 'none', autocorrect: 'off',
      spellcheck: 'false', maxlength: 300, 'aria-describedby': 'volta-e volta-p',
      oninput: () => { form.text = place.value; here = false; start = null; run++; release?.(); ok.textContent = ''; wrong(place, error, ''); },
    });
    const km = el('input', {
      type: 'text', inputmode: 'decimal', id: 'volta-km', name: 'km', value: form.km, autocomplete: 'off', 'aria-describedby': 'volta-ek',
      oninput: () => { form.km = km.value; wrong(km, kmError, ''); },
    });
    const radios = (name, legend, options, current, set) => el('fieldset', {}, el('legend', {}, legend),
      el('div', { class: 'volta-choices' }, options.map(([value, text]) => el('span', { class: 'volta-choice' },
        el('input', { type: 'radio', name, id: `volta-${name}-${value}`, value, checked: value === current, onchange: () => set(value) }),
        el('label', { for: `volta-${name}-${value}` }, text)))));
    const submit = el('button', { class: 'volta-btn volta-primary', type: 'submit' });
    const label = () => { submit.textContent = t.go; };
    label();
    const locate = el('button', {
      class: 'volta-btn', type: 'button', onclick: () => {
        const mine = ++run;
        wrong(place, error, '');
        release?.();
        // Settles with true when it came.
        const asked = new Promise((resolve) => {
          release = (came) => { if (waiting === asked) waiting = null; resolve(came); };
        });
        const finish = release;
        waiting = asked;
        const fail = () => {
          if (mine !== run) { finish(); return; }
          start = null; here = false;
          ok.textContent = ''; wrong(place, error, t.eGeo); place.focus();
          finish();
        };
        if (!navigator.geolocation) { fail(); return; }
        ok.textContent = t.locating;
        navigator.geolocation.getCurrentPosition((p) => {
          if (mine !== run) { finish(); return; }
          start = { lat: p.coords.latitude, lon: p.coords.longitude };
          here = true; form.text = ''; place.value = ''; ok.textContent = t.hereOk;
          finish(true);
        }, fail, { timeout: 15000, maximumAge: 60000 });
      },
    }, t.here);
    const f = el('form', {
      class: 'volta-form', novalidate: true, onsubmit: async (e) => {
        e.preventDefault();
        if (submit.disabled) return;
        submit.disabled = true; submit.textContent = t.planning;
        let mine = run;
        const stop = (text, field) => {
          if (field) { wrong(field, error, text); field.focus(); } else say(text);
        };
        say('');
        try {
          // Pressed before the location came: it is the start asked for. If it
          // fails, or a place is typed meanwhile, they press again.
          let came = true;
          while (waiting) came = await waiting;
          if (!came || !f.isConnected) return;
          const max = form.km.trim() ? Number(form.km.trim().replace(',', '.')) : null;
          if (max !== null && !(max >= 1 && max <= 300)) { wrong(km, kmError, t.eKm); km.focus(); return; }
          mine = ++run;
          // The form stays editable while this loads: plan what was asked for.
          const { mode, minutes } = form;
          if (!here) start = readPoint(form.text);
          if (!start && geocode && /\p{L}/u.test(form.text) && !/^https?:/i.test(form.text.trim())) {
            const found = await geocode(form.text.trim(), code).catch(() => null);
            if (mine !== run) return;
            start = found;
          }
          if (!start) { stop(!form.text.trim() ? t.eStart : geocode ? t.eFound : t.ePoint, place); return; }
          const all = await places();
          if (mine !== run) return;
          const p = plan(all, { start, mode, minutes, km: max });
          if (!p.stops.length) { stop(t.none); return; }
          trip = { mode, gone: 0, ...p };
          marks = {};
          keep();
          history.replaceState(null, '', `#${encodeTrip(trip.mode, trip.stops)}`);
          drawTrip(true);
        } catch {
          if (mine === run) stop(t.eLoad);
        } finally {
          submit.disabled = false; label();
        }
      },
    },
    el('fieldset', {}, el('legend', {}, t.start), locate, ok,
      el('label', { for: 'volta-from' }, geocode ? t.orPlace : t.or), place, error,
      el('p', { class: 'volta-small', id: 'volta-p' }, geocode ? t.privateGeo : t.private, streets && wantsStreets() ? ` ${t.privateArea}` : null)),
    radios('mode', t.how, [['foot', t.foot], ['micro', t.micro], ['car', t.car]], form.mode, (v) => { form.mode = v; }),
    radios('minutes', t.time, TIMES.map((m) => [m, span(m)]), form.minutes, (v) => { form.minutes = v; }),
    el('details', { open: !!form.km }, el('summary', {}, t.limit),
      el('div', { class: 'volta-field' }, el('label', { for: 'volta-km' }, t.km), km, kmError)),
    submit);
    body.replaceChildren(f);
  }
  function wrong(field, at, text) {
    at.textContent = text;
    if (text) field.setAttribute('aria-invalid', 'true'); else field.removeAttribute('aria-invalid');
  }

  // ---- the trip
  const keep = () => writeStore({ app, hash: trip ? encodeTrip(trip.mode, trip.stops) : undefined, marks });
  const nextId = () => (trip.stops.find((s) => !marks[s.id]) || {}).id;

  // What a stop, or several in one mark, needs: the colour of its mark.
  const needClass = (stops) => {
    const photo = stops.some((s) => s.photo);
    const answer = stops.some((s) => s.asks.length);
    return photo && answer ? ' volta-is-both' : photo ? ' volta-is-photo' : answer ? ' volta-is-answer' : '';
  };
  const legend = () => el('ul', { class: 'volta-legend', role: 'list', 'aria-label': t.legend },
    ['photo', 'answer', 'both'].map((k, i) => el('li', {}, el('span', { class: `volta-key volta-is-${k}`, 'aria-hidden': 'true' }), t.keys[i])));

  function drawTrip(focus) {
    const n = trip.stops.length;
    const count = n === 1 ? t.stops1 : fill(t.stopsN, { n });
    const title = el('h2', { tabindex: -1 }, t.title);
    const progress = el('p', { class: 'volta-progress' });
    const list = el('ol', { class: 'volta-stops' });
    const whole = el('div', { class: 'volta-row' });
    const pick = el('select', { id: 'volta-app', onchange: () => { app = pick.value; keep(); drawStops(); } },
      Object.entries(APPS).map(([id, name]) => el('option', { value: id, selected: id === app }, name)));
    const map = el('div', { class: 'volta-sketch' });
    body.replaceChildren(...[
      el('div', { class: 'volta-head' }, title,
        el('p', {}, trip.km ? fill(t.sum, { s: count, km: num(trip.km), t: span(trip.minutes) }) : `${count}.`, ' ', t.approx,
          trip.mode === 'car' ? ` ${t.safe}` : ''),
        trip.gone ? el('p', { class: 'volta-small' }, trip.gone === 1 ? t.gone1 : fill(t.goneN, { n: trip.gone })) : null),
      map, legend(), progress, list,
      el('div', { class: 'volta-foot' },
        whole,
        el('div', { class: 'volta-field volta-inline' }, el('label', { for: 'volta-app' }, t.openWith), pick),
        el('div', { class: 'volta-row' },
          el('button', { class: 'volta-btn', type: 'button', onclick: share }, t.share),
          el('button', { class: 'volta-btn', type: 'button', onclick: leave }, t.again))),
    ]);

    function drawStops() {
      const done = trip.stops.filter((s) => marks[s.id] && marks[s.id] !== 'skipped').length;
      // With some skipped there is nothing left to do, but it is not complete.
      progress.textContent = fill(t.progress, { n: done, m: n }) + (done === n ? `. ${t.allDone}` : '');
      list.replaceChildren(...[
        start ? el('li', { class: 'volta-end' }, el('p', {}, t.startMark)) : null,
        ...trip.stops.map((s, i) => card(s, i)),
        start ? el('li', { class: 'volta-end' }, leg({ legKm: trip.backKm, legMinutes: trip.backMinutes }), el('p', {}, t.end)) : null,
      ].filter(Boolean));
      drawMap();
      const left = trip.stops.filter((s) => !marks[s.id]);
      // Google Maps takes a whole trip of waypoints; the other apps only one
      // destination, so there they go to the next stop (or back to the start).
      const notes = [];
      if (app === 'google') {
        const links = routeLinks(start, left.length || start ? left : trip.stops, trip.mode);
        whole.replaceChildren(...links.map((href, i) => out(href, !left.length && start ? t.back : links.length === 1 ? t.whole : fill(t.wholeN, { i: i + 1, n: links.length }))));
        if (n > 3) notes.push(el('p', { class: 'volta-small' }, t.wholeNote));
      } else {
        const target = left[0] || start || trip.stops[0];
        const text = left.length ? fill(t.nextIn, { app: APPS[app] }) : start ? fill(t.backIn, { app: APPS[app] }) : fill(t.openIn, { app: APPS[app] });
        whole.replaceChildren(out(goLinks(target, trip.mode)[app], text, '', text));
        notes.push(el('p', { class: 'volta-small' }, t.wholeOnly));
      }
      whole.append(...notes);
    }
    function drawMap() {
      const at = view();
      if (!at) { map.replaceChildren(); return; }
      const key = [at.x0, at.y0, at.x1, at.y1].join();
      if (ground?.key !== key) {
        const mine = { key, base: null, coming: !!streets && wantsStreets() };
        ground = mine;
        // Without them (offline, data saver) the sketch is all there is.
        if (mine.coming) {
          streets(at).then((base) => { mine.base = base; }, () => { mine.failed = true; }).then(() => {
            mine.coming = false;
            // The trip may have gone, or changed, while they came.
            if (ground !== mine) return;
            // Back online while this one was still failing: once more.
            if (mine.failed && mine.again) ground = null;
            showMap();
          });
        }
      }
      const { base, coming } = ground;
      map.replaceChildren(...[
        sketch(at, base),
        // The credit is there while they come, so nothing moves when they do.
        el('p', { class: 'volta-small' }, t.straight, base || coming ? [` ${t.mapBy} `,
          el('a', { href: 'https://www.openstreetmap.org/copyright', target: '_blank', rel: 'noopener' }, '\u00a9 OpenStreetMap'), ', ',
          el('a', { href: 'https://protomaps.com', target: '_blank', rel: 'noopener' }, 'Protomaps')] : null),
      ]);
    }
    showMap = () => { if (map.isConnected) drawMap(); };
    const mark = (s, i, value) => {
      if (value) marks[s.id] = value; else delete marks[s.id];
      keep(); drawStops();
      // The button pressed is gone: go to the stop that is next now.
      const to = value ? trip.stops.findIndex((x) => x.id === nextId()) : i;
      const h = to < 0 ? title : list.querySelectorAll('h3')[to];
      h.focus();
      say(progress.textContent);
    };
    const leg = (s) => (!Number.isFinite(s.legKm) || !Number.isFinite(s.legMinutes) ? null
      : el('p', { class: 'volta-leg' }, fill(t.leg, { km: num(Math.max(0.1, s.legKm)), t: span(s.legMinutes) })));
    function card(s, i) {
      const state = marks[s.id];
      const isNext = s.id === nextId();
      const name = textIn(s.name, code);
      const go = sendLinks(s, code);
      const about = (a) => fill(t.of, { a, b: name });
      const need = s.photo && s.asks.length ? t.both : s.photo ? t.photo : t.ask;
      const buttons = el('div', { class: 'volta-row' },
        out(goLinks(s, trip.mode)[app], t.nav, isNext ? ' volta-primary' : '', about(t.nav)),
        s.photo ? out(go.photo, t.send, ' volta-is-photo', about(t.send)) : null,
        go.answers.map((href, k) => out(href, go.answers.length > 1 ? `${t.answer} ${k + 1}` : t.answer, ' volta-is-answer', about(go.answers.length > 1 ? `${t.answer} ${k + 1}` : t.answer))),
        out(go.page, t.page, '', about(t.page)),
        state ? el('button', { class: 'volta-btn', type: 'button', 'aria-label': about(t.undo), onclick: () => mark(s, i, null) }, t.undo) : [
          el('button', { class: 'volta-btn', type: 'button', 'aria-label': about(t.mark), onclick: () => mark(s, i, 'done') }, t.mark),
          el('button', { class: 'volta-btn', type: 'button', 'aria-label': about(t.skip), onclick: () => mark(s, i, 'skipped') }, t.skip),
        ]);
      return el('li', { class: `volta-stop${isNext ? ' volta-next' : ''}${state ? ' volta-past' : ''}`, 'aria-current': isNext ? 'step' : null },
        leg(s),
        el('span', { class: `volta-mark${state ? '' : needClass([s])}`, 'aria-hidden': 'true' }, state === 'done' ? '\u2713' : state ? '\u2013' : String(i + 1)),
        el('div', { class: 'volta-what' },
        el('h3', { tabindex: -1 }, el('span', { class: 'volta-sr' }, `${i + 1}. `), name),
        el('p', { class: 'volta-need' }, state ? t[state] : isNext ? fill(t.of, { a: t.next, b: need.charAt(0).toLowerCase() + need.slice(1) }) : need),
        s.maybe ? el('p', { class: 'volta-small' }, t.maybe) : null,
        state ? null : s.asks.map((a, k) => [
          el('p', { class: 'volta-says' }, s.asks.length > 1 ? `${t.says} (${k + 1})` : t.says),
          a.text.map((x) => el('blockquote', { lang: 'pt' }, x)),
          a.hints.map((h) => el('p', { class: 'volta-small' }, textIn(h, code))),
          el('p', { class: 'volta-small' }, a.credit
            ? [`${t.by} `, el('a', { href: a.credit.url, target: '_blank', rel: 'noopener' }, a.credit.name), ` ${t.on}`]
            : t.osmNote),
        ]),
        isNext ? buttons : el('details', {}, el('summary', { 'aria-label': about(t.more) }, t.more), buttons)));
    }
    drawStops();
    if (focus) title.focus();
  }

  function leave() {
    trip = null; marks = {}; run++; ground = null;
    keep();
    history.replaceState(null, '', location.pathname + location.search);
    say('');
    drawForm();
    body.querySelector('button, input').focus();
  }
  async function share() {
    const url = location.origin + location.pathname + `#${encodeTrip(trip.mode, trip.stops)}`;
    if (navigator.share) {
      try { await navigator.share({ title: t.shareTitle, url }); return; } catch (e) { if (e.name === 'AbortError') return; }
    }
    try { await navigator.clipboard.writeText(url); say(t.copied); } catch { say(t.copyFail); }
  }

  // The part of the world the map shows, in Web Mercator from 0 to 1, as the
  // streets come: the stops and the start with room around them, and never less
  // than some 400 m, so it has streets to show. `trip` is only the stops and the
  // start: the room around them must not choose what the server is asked for.
  const [W, H, PAD, LEAST] = [360, 300, 30, 1.3e-5];
  const world = ({ lat, lon }) => [(lon + 180) / 360, (1 - Math.asinh(Math.tan((lat * Math.PI) / 180)) / Math.PI) / 2];
  function view() {
    const pts = [...trip.stops, ...(start ? [start] : [])].map(world);
    if (pts.length < 2) return null;
    const [xs, ys] = [0, 1].map((i) => pts.map((p) => p[i]));
    const mid = (a) => (Math.min(...a) + Math.max(...a)) / 2;
    const size = (a) => Math.max(Math.max(...a) - Math.min(...a), LEAST);
    const k = Math.min((W - 2 * PAD) / size(xs), (H - 2 * PAD) / size(ys));
    const [x, y] = [mid(xs), mid(ys)];
    return {
      x0: x - W / 2 / k, x1: x + W / 2 / k, y0: y - H / 2 / k, y1: y + H / 2 / k, k,
      trip: { x0: Math.min(...xs), x1: Math.max(...xs), y0: Math.min(...ys), y1: Math.max(...ys) },
    };
  }

  const round = (v) => Math.round(v * 10) / 10;
  // The ground under the trip: green, water and roads by size; and the names, for
  // over its lines, where they fit between the marks (`taken`).
  function drawGround(base, v, taken) {
    const path = (shape, close) => shape.map((line) => {
      let d = '';
      let [px, py] = [NaN, NaN];
      for (let i = 0; i < line.length; i += 2) {
        const [x, y] = [round((line[i] - v.x0) * v.k), round((line[i + 1] - v.y0) * v.k)];
        // Nothing smaller than half a unit would show.
        if (i && i < line.length - 2 && Math.abs(x - px) < 0.5 && Math.abs(y - py) < 0.5) continue;
        d += `${i ? 'L' : 'M'}${x} ${y}`;
        [px, py] = [x, y];
      }
      return close ? `${d}Z` : d;
    }).join('');
    const areas = (list, cls) => list.map((s) => svg('path', { class: cls, d: path(s, true) }));
    const lines = (list, cls) => (list.length ? [svg('path', { class: cls, d: list.map((s) => path(s, false)).join('') })] : []);
    const names = [];
    const clear = (b) => !taken.some((o) => b[0] < o[2] && b[2] > o[0] && b[1] < o[3] && b[3] > o[1]);
    const seen = new Set();
    for (const p of [...base.places].sort((a, b) => a.rank - b.rank)) {
      if (names.length >= 12) break;
      if (seen.has(p.name)) continue; // On the edge of two tiles, it is in both.
      const [x, y] = [round((p.x - v.x0) * v.k), round((p.y - v.y0) * v.k)];
      const half = p.name.length * (p.rank ? 3.1 : 4) + 3;
      const box = [x - half, y - 10, x + half, y + 5];
      if (box[0] < 0 || box[2] > W || box[1] < 0 || box[3] > H || !clear(box)) continue;
      seen.add(p.name); taken.push(box);
      names.push(svg('text', { class: `volta-name${p.rank ? '' : ' volta-name-city'}`, x, y, 'text-anchor': 'middle' }, p.name));
    }
    // Close up, a street as thin as from afar would look like a scratch; and some
    // 8 km across, all of them would be a blur. Only decided here, once they came.
    const wide = v.x1 - v.x0;
    const near = wide < 8e-5;
    // Up to a megabyte in a city: drawn once, not on every mark.
    ground.land ??= svg('g', { class: `volta-ground${near ? ' volta-near' : ''}` },
      svg('rect', { class: 'volta-land', width: W, height: H }),
      ...areas(base.green, 'volta-green'), ...lines(base.rivers, 'volta-river'), ...areas(base.water, 'volta-water'),
      ...lines(wide < 2.5e-4 ? base.roads[2] : [], 'volta-street'), ...lines(base.roads[1], 'volta-road'), ...lines(base.roads[0], 'volta-highway'));
    return [ground.land, svg('g', { class: 'volta-names' }, ...names)];
  }

  // The trip: straight lines between the stops, on the streets when they came.
  function sketch(v, base) {
    const at = (p) => { const [x, y] = world(p); return [round((x - v.x0) * v.k), round((y - v.y0) * v.k)]; };
    const path = [...(start ? [start] : []), ...trip.stops, ...(start ? [start] : [])].map(at);
    // Stops this close share a mark: "3-6".
    const groups = [];
    trip.stops.forEach((s, i) => {
      const [x, y] = at(s);
      const g = groups.at(-1);
      if (g && Math.hypot(x - g.x, y - g.y) < 24) { g.to = i + 1; g.all.push(s); } else groups.push({ x, y, from: i + 1, to: i + 1, all: [s] });
    });
    const next = nextId();
    const dots = groups.map((g) => {
      const text = g.from === g.to ? String(g.from) : `${g.from}\u2013${g.to}`;
      const w = Math.max(22, text.length * 7 + 10);
      g.w = w;
      const todo = g.all.filter((s) => !marks[s.id]);
      const cls = todo.length ? needClass(todo) : ' volta-dot-past';
      return svg('g', { class: `volta-dot${cls}` },
        g.all.some((s) => s.id === next) ? svg('rect', { class: 'volta-ring', x: g.x - w / 2 - 4, y: g.y - 15, width: w + 8, height: 30, rx: 15 }) : null,
        svg('rect', { x: g.x - w / 2, y: g.y - 11, width: w, height: 22, rx: 11 }), svg('text', { x: g.x, y: g.y + 4.5, 'text-anchor': 'middle' }, text));
    });
    const marker = [];
    const taken = groups.map((g) => [g.x - g.w / 2 - 6, g.y - 16, g.x + g.w / 2 + 6, g.y + 16]);
    if (start) {
      const [x, y] = at(start);
      taken.push([x - 12, y - 12, x + 12, y + 12]);
      marker.push(svg('path', { class: 'volta-start', d: `M${x - 9} ${y}L${x} ${y - 9}L${x + 9} ${y}L${x} ${y + 9}Z` }, svg('title', {}, t.startMark)));
    }
    const points = path.map((p) => p.join()).join(' ');
    const [land, names] = base ? drawGround(base, v, taken) : [];
    return svg('svg', { class: `volta-map${base ? ' volta-real' : ''}`, viewBox: `0 0 ${W} ${H}`, role: 'img', 'aria-label': t.map },
      ...(base ? [land, svg('polyline', { class: 'volta-under', points })] : []),
      svg('polyline', { class: 'volta-route', points }), ...(base ? [names] : []), ...dots.reverse(), ...marker);
  }

  // The form, with no trip behind it: one still loading must not come back.
  function noTrip() {
    trip = null; marks = {}; run++; ground = null;
    say('');
    drawForm();
  }
  async function open() {
    const asked = decodeTrip(location.hash);
    if (!asked) { noTrip(); return; }
    start = null; here = false;
    const mine = ++run;
    say(t.planning);
    try {
      const all = await places();
      const r = resume(all, asked);
      if (mine !== run) return;
      say('');
      if (!r.stops.length) { noTrip(); say(t.allDone); return; }
      trip = { mode: asked.mode, ...r };
      // A page anchor followed while this loaded: a reload must find the trip.
      if (!decodeTrip(location.hash)) history.replaceState(history.state, '', `#${encodeTrip(trip.mode, trip.stops)}`);
      const old = readStore();
      // Done on this phone, for this very trip: the same stops, but for those
      // that need nothing any more. A trip that only shares some has its own.
      const still = new Set(all.map((p) => p.id));
      const left = (x) => [...new Set(x.ids.filter((id) => still.has(id)))].sort().join();
      const same = decodeTrip(`#${old.hash}`);
      marks = {};
      if (same && same.mode === asked.mode && left(same) === left(asked)) {
        for (const s of r.stops) {
          const v = (old.marks || {})[s.id];
          if (v === 'done' || v === 'skipped') marks[s.id] = v;
        }
      }
      drawTrip(false);
    } catch {
      if (mine === run) { noTrip(); say(t.eLoad); }
    }
  }
  // The map on the page now: another language draws a new one.
  let showMap = () => {};
  // The streets that failed while offline, or are about to.
  addEventListener('online', () => {
    if (ground?.coming) ground.again = true;
    else if (ground?.failed) { ground = null; showMap(); }
  });
  addEventListener('hashchange', () => {
    // An anchor of the page ("skip to the content"), not a trip: put ours back.
    if (location.hash && !decodeTrip(location.hash)) {
      if (trip) history.replaceState(history.state, '', `#${encodeTrip(trip.mode, trip.stops)}`);
      return;
    }
    start = null; here = false; open();
  });
  open();

  return {
    setLang(next) {
      if (!T[next] || next === code) return;
      code = next; t = T[next];
      say('');
      if (trip) drawTrip(false);
      else if (decodeTrip(location.hash)) open();
      // What the old form was waiting for has nowhere to answer now.
      else { run++; drawForm(); }
    },
  };
}
