import assert from 'node:assert/strict';
import { test } from 'node:test';
import { findPlace, mayAsk, readDirectional } from '../site/nominatim.js';

test('mayAsk: rejects decimal, compass, and DMS coordinates while allowing place names', () => {
  for (const coord of [
    '38.7223, -9.1393',
    '38.72N, 9.14W',
    '38.72° N 9.14° W',
    '38°43′12″N 9°8′24″W',
    '38° 43\' 12" N, 9° 8\' 24" W',
    'N 38°43\'12.5" W 9°8\'24.1"',
    '38°43.2′N 9°8.4′O',
  ]) {
    assert.equal(mayAsk(coord), false, `expected coordinate to be blocked: ${coord}`);
  }
  for (const place of ['Lisboa', 'Porto', 'Rua 25 de Abril, 10, Faro', 'Aveiro 3800']) {
    assert.equal(mayAsk(place), true, `expected place name to be allowed: ${place}`);
  }
});

test('findPlace: never calls remote fetch for DMS coordinates', async () => {
  let called = 0;
  const res = await findPlace('38°43′12″N 9°8′24″W', {
    lang: 'pt',
    current: () => true,
    get: async () => { called++; throw new Error('must not fetch'); },
  });
  assert.equal(res, null);
  assert.equal(called, 0);
  assert.deepEqual(readDirectional('38.72N, 9.14W'), { name: '', lat: 38.72, lon: -9.14, bbox: null });
});
