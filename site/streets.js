// What the trip is drawn on: roads, water, green areas and place names, from the
// group's own copy of OpenStreetMap (one PMTiles file for the whole country, made
// by Postos PT). The web's version of android/core's Streets.kt: no map library,
// and no one else is asked.
//
// The start of a trip is private, and what is asked for says where it is. So the
// server only ever gets whole blocks about 15 km wide (BLOCK_ZOOM) or wider, all
// their tiles in the same order. Which ones, and in how much detail, depends on
// the blocks the trip touches and on nothing else: not on where in them it is, nor
// on how wide it is, nor on the room drawn around it, which stays empty past the
// blocks. Never ask for less, nor choose by anything finer.
export const TILES = 'https://maptiles.ocarroeletrico.com';
const BLOCK_ZOOM = 11;
// How close the tiles are for that many blocks: every street in one or two (about
// 1 MB each in Lisbon or Porto, a tenth of that elsewhere), the main ones in four.
const DETAIL = [[2, 13], [4, 12]];
// More blocks than this across, and wider tiles are asked for instead.
const ACROSS = 3;
const MAX_BYTES = 8 << 20;
const TIMEOUT = 20000;

const GREEN = new Set(['forest', 'wood', 'park', 'garden', 'golf_course', 'grass', 'village_green', 'cemetery']);
const PLACES = { city: 0, town: 1, village: 2, suburb: 3, quarter: 3, neighbourhood: 4, hamlet: 4 };
const text = new TextDecoder();

/** The tiles for a trip's own bounds, { x0, y0, x1, y1 } in Web Mercator from 0 to 1. */
export function tilesFor(trip) {
  const n = 2 ** BLOCK_ZOOM;
  const cell = (v) => Math.min(n - 1, Math.max(0, Math.floor(v * n)));
  let [x0, y0, x1, y1] = [trip.x0, trip.y0, trip.x1, trip.y1].map(cell);
  let far = BLOCK_ZOOM;
  while (Math.max(x1 - x0, y1 - y0) >= ACROSS) { [x0, y0, x1, y1] = [x0, y0, x1, y1].map((c) => c >> 1); far--; }
  const blocks = [];
  for (let y = y0; y <= y1; y++) for (let x = x0; x <= x1; x++) blocks.push({ x, y });
  const z = far < BLOCK_ZOOM ? far : DETAIL.find(([most]) => blocks.length <= most)?.[1] ?? far;
  const per = 2 ** (z - far);
  return blocks.flatMap((b) => Array.from({ length: per * per }, (_, i) => ({ z, x: b.x * per + (i % per), y: b.y * per + Math.floor(i / per) })));
}

/** Where a tile comes in the file: along a Hilbert curve, after every smaller zoom. */
export function tileId({ z, x, y }) {
  let id = (4 ** z - 1) / 3;
  for (let s = 2 ** (z - 1); s >= 1; s /= 2) {
    const right = x & s ? 1 : 0;
    const down = y & s ? 1 : 0;
    id += s * s * ((3 * right) ^ down);
    x &= s - 1;
    y &= s - 1;
    if (!down) {
      if (right) { x = s - 1 - x; y = s - 1 - y; }
      [x, y] = [y, x];
    }
  }
  return id;
}

// Just enough of Protocol Buffers to read a tile.
class Proto {
  constructor(bytes) { this.data = bytes; this.at = 0; }
  get more() { return this.at < this.data.length; }
  varint() {
    let n = 0;
    for (let by = 1; ; by *= 128) {
      if (!this.more) throw new Error('Cut short');
      const b = this.data[this.at++];
      n += (b & 127) * by;
      if (b < 128) return n;
    }
  }
  signed() { const n = this.varint(); return n % 2 ? -(n + 1) / 2 : n / 2; }
  bytes() {
    const length = this.varint();
    if (length > this.data.length - this.at) throw new Error('Cut short');
    return this.data.subarray(this.at, this.at += length);
  }
  *fields() {
    while (this.more) {
      const key = this.varint();
      const kind = key & 7;
      if (kind === 0) yield [key >>> 3, this.varint()];
      else if (kind === 2) yield [key >>> 3, this.bytes()];
      else if (kind === 1) this.at += 8;
      else if (kind === 5) this.at += 4;
      else throw new Error('Not a tile');
    }
  }
}
const numbers = (bytes) => { const p = new Proto(bytes); const out = []; while (p.more) out.push(p.varint()); return out; };

const gunzip = async (bytes) => new Uint8Array(await new Response(new Blob([bytes]).stream().pipeThrough(new DecompressionStream('gzip'))).arrayBuffer());

/** The lines or rings of a feature, each a list of x, y, x, y... in the view's units. */
function shapes(bytes, { z, x: tx, y: ty }, extent) {
  const n = 2 ** z;
  const p = new Proto(bytes);
  const out = [];
  let [x, y] = [0, 0];
  while (p.more) {
    const command = p.varint();
    if ((command & 7) === 7) continue; // Close: every ring here is filled, which closes it.
    if ((command & 7) === 1) out.push([]);
    for (let i = command >>> 3; i > 0; i--) {
      x += p.signed(); y += p.signed();
      out.at(-1)?.push((tx + x / extent) / n, (ty + y / extent) / n);
    }
  }
  return out;
}

const touches = (line, v) => {
  let [x0, y0, x1, y1] = [Infinity, Infinity, -Infinity, -Infinity];
  for (let i = 0; i < line.length; i += 2) {
    x0 = Math.min(x0, line[i]); x1 = Math.max(x1, line[i]);
    y0 = Math.min(y0, line[i + 1]); y1 = Math.max(y1, line[i + 1]);
  }
  return x0 <= v.x1 && x1 >= v.x0 && y0 <= v.y1 && y1 >= v.y0;
};

/** Adds to `base` what a tile (a Mapbox Vector Tile, Protomaps' layers) has in the view. */
export function readTile(bytes, tile, view, base) {
  for (const [field, layer] of new Proto(bytes).fields()) {
    if (field !== 3) continue;
    let name = '';
    let extent = 4096;
    const [features, keys, values] = [[], [], []];
    for (const [f, v] of new Proto(layer).fields()) {
      if (f === 1) name = text.decode(v);
      else if (f === 2) features.push(v);
      else if (f === 3) keys.push(text.decode(v));
      else if (f === 4) values.push([...new Proto(v).fields()].map(([k, x]) => (k === 1 ? text.decode(x) : x))[0]);
      else if (f === 5) extent = v;
    }
    if (!['water', 'landuse', 'roads', 'places'].includes(name)) continue;
    for (const feature of features) {
      let [type, tags, shape] = [0, [], null];
      for (const [f, v] of new Proto(feature).fields()) {
        if (f === 2) tags = numbers(v); else if (f === 3) type = v; else if (f === 4) shape = v;
      }
      if (!shape) continue;
      const about = {};
      for (let i = 0; i < tags.length; i += 2) about[keys[tags[i]]] = values[tags[i + 1]];
      const { kind, kind_detail: detail } = about;
      // One path per feature: the rings of an island must stay with its lake.
      const add = (list) => { const s = shapes(shape, tile, extent).filter((l) => l.length >= 4 && touches(l, view)); if (s.length) list.push(s); };
      if (name === 'water') {
        if (type === 3) add(base.water); else if (type === 2 && kind === 'river') add(base.rivers);
      } else if (name === 'landuse') {
        if (type === 3 && GREEN.has(kind)) add(base.green);
      } else if (name === 'roads') {
        if (type !== 2) continue;
        if (kind === 'highway') add(base.roads[0]);
        else if (kind === 'major_road') add(base.roads[1]);
        else if (kind === 'minor_road' || detail === 'living_street') add(base.roads[2]);
      } else if (type === 1 && about.name && Object.hasOwn(PLACES, detail)) {
        for (const [x, y] of shapes(shape, tile, extent)) {
          if (x >= view.x0 && x <= view.x1 && y >= view.y0 && y <= view.y1) base.places.push({ name: String(about.name), x, y, rank: PLACES[detail] });
        }
      }
    }
  }
  return base;
}

/**
 * What there is to draw in a view, from the blocks its `trip` touches: { water, rivers, green, roads: [motorways, main
 * roads, streets], places }, null where the file has nothing, or it throws (offline, no such file, an old browser).
 */
export async function streets(view, { get = fetch } = {}) {
  const ask = async (url, init) => {
    const res = await get(url, { credentials: 'omit', signal: AbortSignal.timeout(TIMEOUT), ...init });
    if (!res.ok) throw new Error(`${url}: HTTP ${res.status}`);
    return res;
  };
  // Says which file is today's: never from the cache.
  const { pmtiles } = await (await ask(`${TILES}/current.json`, { cache: 'no-store' })).json();
  if (!/^[\w.-]+\.pmtiles$/.test(pmtiles ?? '')) throw new Error('current.json');
  let total = 0;
  const read = async (from, length) => {
    total += length;
    if (!(length > 0 && total <= MAX_BYTES)) throw new Error('Too big');
    const res = await ask(`${TILES}/${pmtiles}`, { headers: { Range: `bytes=${from}-${from + length - 1}` } });
    // The whole country, to whoever ignores the range: not that.
    if (res.status !== 206) { await res.body?.cancel(); throw new Error('No ranges'); }
    return new Uint8Array(await res.arrayBuffer());
  };

  // PMTiles 3, with its index and its tiles in gzip. The root index is in the
  // first 16 KB, as the format asks; one more request if it ever is not.
  const first = await read(0, 16384);
  const header = new DataView(first.buffer, first.byteOffset, 127);
  const long = (at) => Number(header.getBigUint64(at, true));
  if (text.decode(first.subarray(0, 7)) !== 'PMTiles' || first[7] !== 3 || first[97] !== 2 || first[98] !== 2) throw new Error('Not the map');
  const index = async (bytes) => {
    const p = new Proto(await gunzip(bytes));
    const n = p.varint();
    const list = (f) => Array.from({ length: n }, f);
    let id = 0;
    const entries = list(() => ({ id: id += p.varint() }));
    for (const e of entries) e.run = p.varint();
    for (const e of entries) e.length = p.varint();
    entries.forEach((e, i) => { const at = p.varint(); e.from = at || !i ? at - 1 : entries[i - 1].from + entries[i - 1].length; });
    return entries;
  };
  const [rootAt, rootLength] = [long(8), long(16)];
  const root = await index(rootAt + rootLength <= first.length ? first.subarray(rootAt, rootAt + rootLength) : await read(rootAt, rootLength));
  const leaves = new Map();
  const find = async (id) => {
    let entries = root;
    for (let depth = 0; depth < 4; depth++) {
      const e = entries.findLast((x) => x.id <= id);
      if (!e) return null;
      if (e.run) return id < e.id + e.run ? e : null;
      if (!leaves.has(e.from)) leaves.set(e.from, await index(await read(long(40) + e.from, e.length)));
      entries = leaves.get(e.from);
    }
    return null;
  };

  const found = [];
  for (const tile of tilesFor(view.trip)) {
    const e = await find(tileId(tile));
    if (e) found.push({ tile, from: e.from, length: e.length });
  }
  // Out of the country's file: nothing to draw, not an empty map.
  if (!found.length) return null;
  // Neighbours on the map are together in the file: one request for what is.
  const pieces = [];
  for (const { from, length } of found.toSorted((a, b) => a.from - b.from)) {
    const last = pieces.at(-1);
    if (last && from <= last.from + last.length) last.length = Math.max(last.length, from + length - last.from);
    else pieces.push({ from, length });
  }
  await Promise.all(pieces.map(async (p) => { p.bytes = await read(long(56) + p.from, p.length); }));

  const base = { water: [], rivers: [], green: [], roads: [[], [], []], places: [] };
  for (const { tile, from, length } of found) {
    const p = pieces.find((x) => from >= x.from && from < x.from + x.length);
    readTile(await gunzip(p.bytes.subarray(from - p.from, from - p.from + length)), tile, view, base);
  }
  return base;
}
