// site/streets.js on a small PMTiles file made here: what is asked of the server
// (whole blocks, never a position) and what comes out to draw.
import test from 'node:test';
import assert from 'node:assert/strict';
import { gzipSync } from 'node:zlib';
import { TILES, streets as streetsIn, tileId, tilesFor } from '../site/streets.js';

/** A trip with no room around it. */
const streets = (view, options) => streetsIn({ ...view, trip: view }, options);

const world = (lat, lon) => [(lon + 180) / 360, (1 - Math.asinh(Math.tan((lat * Math.PI) / 180)) / Math.PI) / 2];
/** A view `km` across around a point. */
const around = (lat, lon, km) => {
  const [x, y] = world(lat, lon);
  const d = km / 2 / (40075 * Math.cos((lat * Math.PI) / 180));
  return { x0: x - d, x1: x + d, y0: y - d, y1: y + d };
};

// ---- writing: Protocol Buffers, a vector tile, a PMTiles 3 file
const varint = (n) => { const out = []; do { out.push(n % 128 + (n >= 128 ? 128 : 0)); n = Math.floor(n / 128); } while (n); return out; };
const field = (id, value) => (typeof value === 'number' ? [...varint(id * 8), ...varint(value)] : [...varint(id * 8 + 2), ...varint(value.length), ...value]);
const utf8 = (s) => [...new TextEncoder().encode(s)];
const zig = (n) => (n < 0 ? -2 * n - 1 : 2 * n);
/** Lines in a tile's own units, 0 to 4096; `close` for the rings of an area. */
const drawn = (lines, close) => {
  let [x, y] = [0, 0];
  const step = ([a, b]) => { const s = [...varint(zig(a - x)), ...varint(zig(b - y))]; [x, y] = [a, b]; return s; };
  return lines.flatMap(([first, ...rest]) => [...varint(9), ...step(first), ...(rest.length ? varint(rest.length * 8 + 2) : []), ...rest.flatMap(step), ...(close ? varint(15) : [])]);
};
const layer = (name, features) => {
  const [keys, values] = [[], []];
  const at = (list, v) => { if (!list.includes(v)) list.push(v); return list.indexOf(v); };
  const body = features.flatMap(({ type, lines, ...tags }) => field(2, [
    ...field(2, Object.entries(tags).flatMap(([k, v]) => [...varint(at(keys, k)), ...varint(at(values, v))])),
    ...field(3, type), ...field(4, drawn(lines, type === 3)),
  ]));
  return field(3, [...field(1, utf8(name)), ...body, ...keys.flatMap((k) => field(3, utf8(k))), ...values.flatMap((v) => field(4, field(1, utf8(v)))), ...field(5, 4096)]);
};
const index = (entries) => {
  const ids = entries.map((e, i) => e.id - (i ? entries[i - 1].id : 0));
  return gzipSync(Uint8Array.from([entries.length, ...ids, ...entries.map((e) => e.run), ...entries.map((e) => e.length), ...entries.map((e) => e.from + 1)].flatMap(varint)));
};
/** One tile everywhere, but in another place of the file for each zoom, through a
 * leaf index. `from`: the first zoom it has; `rootAt`: where its root index is. */
function country(tile, { from = 0, rootAt = 127 } = {}) {
  const one = gzipSync(Uint8Array.from(tile));
  const zooms = Array.from({ length: 15 }, (_, z) => z);
  const bytes = Buffer.concat(zooms.map(() => one));
  const leaf = index(zooms.slice(from).map((z) => ({ id: (4 ** z - 1) / 3, run: 4 ** z, length: one.length, from: z * one.length })));
  const root = index([{ id: 0, run: 0, length: leaf.length, from: 0 }]);
  const file = Buffer.alloc(20000 + bytes.length);
  file.write('PMTiles'); file[7] = 3; file[97] = 2; file[98] = 2;
  for (const [at, v] of [[8, rootAt], [16, root.length], [40, 18000], [56, 20000]]) file.writeBigUInt64LE(BigInt(v), at);
  root.copy(file, rootAt); leaf.copy(file, 18000); bytes.copy(file, 20000);
  return file;
}
function server(file, { ranges = true, name = 'pt.pmtiles' } = {}) {
  const asked = [];
  return {
    asked,
    get: async (url, init) => {
      const range = init.headers?.Range;
      asked.push([url, range]);
      if (!range) return new Response(JSON.stringify({ pmtiles: name }));
      const [from, to] = range.match(/\d+/g).map(Number);
      return ranges ? new Response(file.subarray(from, to + 1), { status: 206 }) : new Response(file);
    },
  };
}
const TILE = [
  ...layer('water', [{ type: 3, kind: 'lake', lines: [[[0, 0], [4096, 0], [4096, 4096], [0, 4096]], [[1000, 1000], [1000, 2000], [2000, 2000]]] }, { type: 2, kind: 'stream', lines: [[[0, 0], [4096, 4096]]] }]),
  ...layer('landuse', [{ type: 3, kind: 'park', lines: [[[0, 0], [4096, 0], [4096, 4096]]] }, { type: 3, kind: 'industrial', lines: [[[0, 0], [4096, 0], [4096, 4096]]] }]),
  ...layer('roads', [
    { type: 2, kind: 'highway', kind_detail: 'motorway', lines: [[[0, 0], [4096, 4096]]] }, { type: 2, kind: 'major_road', lines: [[[0, 4096], [4096, 0]]] },
    { type: 2, kind: 'minor_road', lines: [[[0, 2048], [4096, 2048]]] }, { type: 2, kind: 'other', kind_detail: 'living_street', lines: [[[2048, 0], [2048, 4096]]] },
    { type: 2, kind: 'path', lines: [[[0, 0], [4096, 0]]] }, { type: 2, kind: 'rail', lines: [[[0, 0], [4096, 0]]] },
  ]),
  ...layer('places', [{ type: 1, kind: 'locality', kind_detail: 'city', name: 'Aldeia \u00c1', lines: [[[2048, 2048]]] }, { type: 1, kind: 'locality', kind_detail: 'farm', name: 'Quinta', lines: [[[2048, 2048]]] }]),
];

test('streets: the server gets whole blocks, the same wherever in them the trip is', async () => {
  // A block about 15 km wide, and three walks in different corners of it.
  const n = 2 ** 11;
  const [bx, by] = [976, 768];
  const walks = [[0.2, 0.2], [0.8, 0.3], [0.5, 0.8]].map(([dx, dy]) => ({ x0: (bx + dx) / n, x1: (bx + dx + 0.1) / n, y0: (by + dy) / n, y1: (by + dy + 0.1) / n }));
  const asked = [];
  for (const view of walks) {
    const s = server(country(TILE));
    await streets(view, s);
    asked.push(s.asked);
    assert.ok(tilesFor(view).every((t) => t.x >> (t.z - 11) === bx && t.y >> (t.z - 11) === by));
  }
  assert.deepEqual(asked[1], asked[0]);
  assert.deepEqual(asked[2], asked[0]);
  // Every tile of the block, whatever the zoom.
  for (const km of [0.5, 3, 12]) {
    const tiles = tilesFor(around(41.157, -8.62, km));
    const { z } = tiles[0];
    assert.ok(z >= 12 && z <= 13);
    const blocks = Map.groupBy(tiles, (t) => `${t.x >> (z - 11)}/${t.y >> (z - 11)}`);
    for (const list of blocks.values()) assert.equal(new Set(list.map((t) => `${t.x}/${t.y}`)).size, 4 ** (z - 11));
  }
});

test('streets: with the stops where they are, moving the start in its block changes nothing', async () => {
  const n = 2 ** 11;
  // A stop, and starts further and further from it: in its block, in the next and four away.
  const stop = [976.1, 768.1];
  for (const [dx, dy] of [[0, 0], [1, 0], [1, 1], [4, 0]]) {
    const asked = [];
    for (const [fx, fy] of [[0.11, 0.11], [0.2, 0.15], [0.5, 0.5], [0.9, 0.3], [0.95, 0.95]]) {
      const s = server(country(TILE));
      await streets({ x0: stop[0] / n, y0: stop[1] / n, x1: (976 + dx + fx) / n, y1: (768 + dy + fy) / n }, s);
      asked.push(s.asked);
    }
    for (const a of asked) assert.deepEqual(a, asked[0], `${dx}, ${dy}`);
  }
  // And any view at all: the same blocks, the same tiles.
  const seen = new Map();
  for (let i = 0; i < 3000; i++) {
    const [x, y, w, h] = [970 + (i * 0.37) % 9, 760 + (i * 0.73) % 9, (i * 0.0137) % 7, (i * 0.0211) % 7];
    const key = [x, y, x + w, y + h].map(Math.floor).join();
    const tiles = JSON.stringify(tilesFor({ x0: x / n, y0: y / n, x1: (x + w) / n, y1: (y + h) / n }));
    assert.equal(seen.get(key) ?? tiles, tiles, key);
    seen.set(key, tiles);
  }
  assert.ok(seen.size < 3000);
});

test('streets: a longer trip asks for wider tiles, and never for many', () => {
  const zooms = [1, 12, 25, 60, 150, 600].map((km) => {
    const tiles = tilesFor(around(39.5, -8.4, km));
    assert.ok(tiles.length <= 32, `${km} km: ${tiles.length}`);
    return tiles[0].z;
  });
  assert.deepEqual(zooms, zooms.toSorted((a, b) => b - a));
  assert.ok(zooms[2] <= 11);
});

test('streets: where a tile comes in the file, as in the PMTiles specification', () => {
  assert.deepEqual([[0, 0, 0], [1, 0, 0], [1, 0, 1], [1, 1, 1], [1, 1, 0], [2, 0, 0]].map(([z, x, y]) => tileId({ z, x, y })), [0, 1, 2, 3, 4, 5]);
  // No tile twice, none out of its zoom.
  const ids = Array.from({ length: 256 }, (_, i) => tileId({ z: 4, x: i % 16, y: i >> 4 })).sort((a, b) => a - b);
  assert.deepEqual(ids, Array.from({ length: 256 }, (_, i) => 85 + i));
});

test('streets: what there is to draw, by kind, and nothing else', async () => {
  const view = around(41.157, -8.62, 3);
  const s = server(country(TILE));
  const base = await streets(view, s);
  assert.equal(s.asked[0][0], `${TILES}/current.json`);
  assert.ok(s.asked.slice(1).every(([url, range]) => url === `${TILES}/pt.pmtiles` && range));
  for (const list of [base.water, base.green, ...base.roads]) assert.ok(list.length);
  assert.equal(base.rivers.length, 0);
  // Two kinds of street, one line each; no paths, no rails.
  assert.equal(base.roads[2].length % 2, 0);
  assert.ok(base.places.length > 0);
  assert.ok(base.places.every((p) => p.name === 'Aldeia \u00c1' && p.rank === 0 && p.x >= view.x0 && p.x <= view.x1 && p.y >= view.y0 && p.y <= view.y1));
});

test('streets: throws rather than draw something else, or download the country', async () => {
  const view = around(41.157, -8.62, 3);
  const file = country(TILE);
  await assert.rejects(streets(view, server(file, { ranges: false })), /No ranges/);
  await assert.rejects(streets(view, server(file, { name: '../x' })), /current\.json/);
  await assert.rejects(streets(view, server(Buffer.alloc(20000))), /Not the map/);
  await assert.rejects(streets(view, { get: async () => { throw new TypeError('offline'); } }), /offline/);
  await assert.rejects(streets(view, { get: async () => new Response('', { status: 503 }) }), /HTTP 503/);
});

test('streets: a root index past the first 16 KB is asked for, and nothing to draw is null', async () => {
  const view = around(41.157, -8.62, 3);
  const s = server(country(TILE, { rootAt: 17000 }));
  assert.ok((await streets(view, s)).roads[0].length);
  assert.equal(s.asked.filter(([, range]) => range?.startsWith('bytes=17000-')).length, 1);
  // A file that starts closer than this trip needs: out of what it covers.
  assert.equal(await streets(view, server(country(TILE, { from: 14 }))), null);
});
