import { test } from 'node:test';
import assert from 'node:assert/strict';
import worker, { sourceOf, versionIn } from '../src/index.js';

const CHROME = 'Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Mobile Safari/537.36';
const RELEASES = 'https://github.com/CarregaErvilhas/CaboSolto/releases';

function ask(path, { method = 'GET', headers = {}, write } = {}) {
  const points = [];
  const env = { DOWNLOADS: { writeDataPoint: write ?? ((p) => points.push(p)) } };
  const request = new Request(`https://download.ocarroeletrico.com${path}`, { method, headers: { 'User-Agent': CHROME, ...headers } });
  Object.defineProperty(request, 'cf', { value: { country: 'PT' } });
  return { res: worker.fetch(request, env), points };
}

test('the newest version, and one by its number', () => {
  const latest = ask('/cabosolto.apk');
  assert.equal(latest.res.status, 302);
  assert.equal(latest.res.headers.get('Location'), `${RELEASES}/latest/download/cabosolto.apk`);
  assert.equal(latest.res.headers.get('Cache-Control'), 'no-store');
  assert.deepEqual(latest.points, [{ indexes: ['cabosolto.apk'], blobs: ['cabosolto.apk', 'latest', 'browser', 'PT'] }]);

  const update = ask('/cabosolto-0.8.1.apk', { headers: { 'User-Agent': 'CaboSolto-Android/0.8.0' } });
  assert.equal(update.res.headers.get('Location'), `${RELEASES}/download/android-v0.8.1/cabosolto.apk`);
  assert.deepEqual(update.points[0].blobs, ['cabosolto.apk', '0.8.1', 'app', 'PT']);
});

test('nothing else is sent anywhere, or counted', () => {
  for (const path of ['/', '/other.apk', '/cabosolto-0.8.apk', '/cabosolto-0.8.1-beta.apk', '/cabosolto-..%2F..%2Fx.apk', '/x/cabosolto.apk', '/cabosolto.apk/']) {
    const { res, points } = ask(path);
    assert.equal(res.status, 404, path);
    assert.equal(points.length, 0, path);
  }
  assert.equal(versionIn('/cabosolto-0.8.1.apk\n'), null);
  assert.equal(ask('/cabosolto.apk', { method: 'POST' }).res.status, 405);
});

test('a look at the address, or the rest of a download, is not another download', () => {
  for (const o of [{ method: 'HEAD' }, { headers: { Range: 'bytes=1000-' } }]) {
    const { res, points } = ask('/cabosolto.apk', o);
    assert.equal(res.status, 302);
    assert.equal(points.length, 0);
  }
  assert.equal(ask('/cabosolto.apk', { headers: { Range: 'bytes=0-' } }).points.length, 1);
});

test('a count that fails does not stop the download', (t) => {
  t.mock.method(console, 'error', () => {});
  assert.equal(ask('/cabosolto.apk', { write: () => { throw new Error('down'); } }).res.status, 302);
});

test('tells updates, browsers and the rest apart', () => {
  assert.equal(sourceOf(CHROME), 'browser');
  assert.equal(sourceOf('Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)'), 'other');
  assert.equal(sourceOf('curl/8.7.1'), 'other');
  assert.equal(sourceOf(''), 'other');
});
