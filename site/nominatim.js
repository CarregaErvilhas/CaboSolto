// The one place that asks OpenStreetMap's Nominatim for an address or a town:
// the starting point of "Caça aos Postos" when it is written instead of
// picked on the phone. As its usage policy asks: only on submit (never per
// keystroke), at most one request a second, limited to Portugal. The browser
// identifies the site with the Referer (origin only).
// Coordinates are read here, on the device: decimals and compass forms
// ("38.72N, 9.14W") never reach Nominatim.

export const NOMINATIM = 'https://nominatim.openstreetmap.org';
const GAP_MS = 1100;
const TIMEOUT_MS = 20_000;
let lastAt = 0;
let queue = Promise.resolve();

const NUM = String.raw`[+-]?\d{1,3}(?:[.,]\d+)?`;
const DIR = String.raw`[NSEWO]`;
const DIRECTIONAL = new RegExp(
  String.raw`^\s*(?:(${DIR})\s*)?(${NUM})\s*°?\s*(${DIR})?(?:\s*[,;/]\s*|\s+)(?:(${DIR})\s*)?(${NUM})\s*°?\s*(${DIR})?\s*$`,
  'i',
);
const COORD_PAIR = new RegExp(
  String.raw`^\s*(?:${DIR}\s*)?${NUM}\s*°?\s*(?:${DIR})?(?:\s*[,;/]\s*|\s+)(?:${DIR}\s*)?${NUM}\s*°?\s*(?:${DIR})?\s*$`,
  'i',
);
const DMS_PART = String.raw`(?:${DIR}\s*)?[+-]?\d{1,3}\s*°\s*\d{1,2}(?:[.,]\d+)?\s*(?:['′’]\s*(?:\d{1,2}(?:[.,]\d+)?\s*(?:["″”]|''))?)?\s*(?:${DIR})?`;
const DMS_PAIR = new RegExp(
  String.raw`^\s*${DMS_PART}(?:\s*[,;/]\s*|\s+)${DMS_PART}\s*$`,
  'i',
);

/** Only text with a letter that is not a coordinate pair is sent: numbers and
 * symbols alone, and coordinates (including compass and DMS forms), stay local. */
export const mayAsk = (/** @type {string} */ q) => /\p{L}/u.test(q) && !COORD_PAIR.test(q) && !DMS_PAIR.test(q);

/** @typedef {{ south: number, north: number, west: number, east: number }} Box */
/** @typedef {{ name: string, lat: number, lon: number, bbox: Box | null }} Place */

/** Coordinates with compass letters, such as "38.72N, 9.14W" or
 * "38.72° N 9.14° W", read on the device. Null when the text is not a pair of
 * latitude and longitude with compass letters (or is out of range). */
/** @returns {Place | null} */
export function readDirectional(/** @type {string} */ q) {
  const m = DIRECTIONAL.exec(String(q));
  if (!m) return null;
  const sides = [
    { pre: m[1], num: m[2], post: m[3] },
    { pre: m[4], num: m[5], post: m[6] },
  ].map(({ pre, num, post }) => {
    if (pre && post && pre.toUpperCase() !== post.toUpperCase()) return null;
    const dir = (pre || post || '').toUpperCase();
    if (!dir) return null;
    const value = Math.abs(Number(num.replace(',', '.')));
    if (!Number.isFinite(value)) return null;
    const lat = dir === 'N' || dir === 'S';
    return { lat, value: dir === 'S' || dir === 'W' || dir === 'O' ? -value : value };
  });
  if (sides.some((s) => !s)) return null;
  const aLat = sides.find((s) => s.lat);
  const aLon = sides.find((s) => !s.lat);
  if (!aLat || !aLon) return null;
  if (Math.abs(aLat.value) > 90 || Math.abs(aLon.value) > 180) return null;
  return { name: '', lat: aLat.value, lon: aLon.value, bbox: null };
}

/** @returns {Place | null} */
export function readPlace(/** @type {any} */ hit) {
  const lat = Number(hit?.lat);
  const lon = Number(hit?.lon);
  if (!hit || !Number.isFinite(lat) || !Number.isFinite(lon)) return null;
  // Nominatim's order: south, north, west, east.
  const b = hit.boundingbox?.map(Number);
  const bbox = b?.length === 4 && b.every(Number.isFinite) ? { south: b[0], north: b[1], west: b[2], east: b[3] } : null;
  return { name: String(hit.display_name ?? ''), lat, lon, bbox };
}

/**
 * The first place Nominatim finds for q, or null when it finds none (or q is
 * not sent). Undefined when `current` says a newer search replaced this one
 * while it waited its turn: nothing was sent.
 * @param {string} q
 * @param {{ lang: string, current: () => boolean, asking?: () => void,
 *   get?: (url: string, init: any) => Promise<{ ok: boolean, status: number, json: () => Promise<any> }> }} options
 * @returns {Promise<Place | null | undefined>}
 */
export async function findPlace(q, { lang, current, asking, get = fetch }) {
  const local = readDirectional(q);
  if (local) return local;
  if (!mayAsk(q)) return null;
  // Turns reserve the next request slot one at a time; recheck the gap after
  // every wait, in case the clock rounds or another turn already took it.
  const turn = queue.then(async () => {
    let wait = lastAt + GAP_MS - Date.now();
    while (wait > 0) {
      await new Promise((ok) => setTimeout(ok, wait));
      wait = lastAt + GAP_MS - Date.now();
    }
    if (!current()) return false;
    lastAt = Date.now();
    return true;
  });
  queue = turn.catch(() => false);
  if (!(await turn)) return undefined;
  asking?.();
  const url = `${NOMINATIM}/search?format=jsonv2&limit=1&countrycodes=pt` +
    `&accept-language=${lang === 'pt' ? 'pt-PT' : 'en'}&q=${encodeURIComponent(q.slice(0, 200))}`;
  const res = await get(url, { referrerPolicy: 'strict-origin', credentials: 'omit', signal: AbortSignal.timeout(TIMEOUT_MS) });
  if (!res.ok) throw new Error('nominatim ' + res.status);
  const [hit] = await res.json();
  return readPlace(hit);
}
