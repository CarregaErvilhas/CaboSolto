import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { answers } from './trips.mjs';

// The Android app plans its trips in Kotlin, tested on the same file (android/core, VoltaTest).
test('the trips, links and starts of the fixture come out as the Android app has them', () => {
  const file = JSON.parse(readFileSync(new URL('./fixtures/trips.json', import.meta.url), 'utf8'));
  const { places, ...parts } = file;
  const asked = Object.fromEntries(Object.entries(parts).map(([k, rows]) => [k, rows.map((r) => r.ask)]));
  const got = answers({ places, ...asked });
  for (const [k, rows] of Object.entries(parts)) {
    assert.ok(rows.length > 2, k);
    rows.forEach((r, i) => assert.deepEqual(got[k][i], r.answer, `${k}: ${JSON.stringify(r.ask)}. On purpose? node test/make-trips.mjs, and the same change in android/core`));
  }
});
