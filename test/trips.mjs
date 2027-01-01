// What the engine and the page answer to each part of fixtures/trips.json.
import { decodeTrip, encodeTrip, plan, readMissions, resume, routeLinks } from '../volta.js';
import { readPoint } from '../volta-ui.js';
import { mayAsk, readDirectional } from '../site/nominatim.js';

const round = (x) => (x === null ? null : Math.round(x * 1e6) / 1e6);
const trip = (t) => ({
  stops: t.stops.map((s) => [s.id, round(s.legKm), round(s.legMinutes), s.stopMinutes]),
  km: round(t.km), minutes: round(t.minutes), backKm: round(t.backKm), backMinutes: round(t.backMinutes),
});
// As the form does with what is typed, in volta-ui.js and then in findPlace().
function start(text) {
  const point = readPoint(text);
  if (point) return point;
  if (!/\p{L}/u.test(text) || /^https?:/i.test(text.trim())) return null;
  const local = readDirectional(text.trim());
  return local ? { lat: local.lat, lon: local.lon } : mayAsk(text.trim()) ? 'ask' : null;
}

export function answers({ places, plans, resumes, routes, hashes, typed }) {
  const list = readMissions({ v: 1, places });
  return {
    plans: plans.map((o) => trip(plan(list, o))),
    resumes: resumes.map((o) => { const t = resume(list, o); return { ...trip(t), gone: t.gone }; }),
    routes: routes.map((r) => routeLinks(r.start, r.stops, r.mode)),
    hashes: hashes.map((h) => { const t = decodeTrip(h); return t && { ...t, link: encodeTrip(t.mode, t.ids.map((id) => ({ id }))) }; }),
    typed: typed.map(start),
  };
}
