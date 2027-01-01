// download.ocarroeletrico.com: counts each download of the Android app and sends the
// browser, or the app, on to the signed file, which stays in the GitHub release.
const RELEASES = 'https://github.com/CarregaErvilhas/CaboSolto/releases';
const FILE = 'cabosolto.apk';

/** The version a path asks for ('latest' when it names none), or null for any other path. */
export function versionIn(path) {
  const m = /^\/cabosolto(?:-(\d{1,3}\.\d{1,2}\.\d{1,2}))?\.apk$/.exec(path);
  return m && (m[1] ?? 'latest');
}

export const fileUrl = (version) =>
  version === 'latest' ? `${RELEASES}/latest/download/${FILE}` : `${RELEASES}/download/android-v${version}/${FILE}`;

/** Who asks, and no more than this: an update from the app, a browser, or anything else. */
export function sourceOf(userAgent) {
  if (/^CaboSolto-Android\//.test(userAgent)) return 'app';
  return /^Mozilla\//.test(userAgent) && !/bot|crawl|spider|preview/i.test(userAgent) ? 'browser' : 'other';
}

/** A download that goes on from the middle was counted when it began. */
const starts = (range) => !range || /^bytes=0-/.test(range);

function count(request, env, version) {
  try {
    env.DOWNLOADS.writeDataPoint({
      indexes: [FILE],
      blobs: [FILE, version, sourceOf(request.headers.get('User-Agent') ?? ''), request.cf?.country ?? ''],
    });
  } catch (e) {
    // The file matters more than the count.
    console.error('count failed', e);
  }
}

export default {
  fetch(request, env) {
    if (request.method !== 'GET' && request.method !== 'HEAD') {
      return new Response('Method not allowed\n', { status: 405, headers: { Allow: 'GET, HEAD' } });
    }
    const version = versionIn(new URL(request.url).pathname);
    if (!version) return new Response('Not found\n', { status: 404 });
    if (request.method === 'GET' && starts(request.headers.get('Range'))) count(request, env, version);
    // Never kept: the next download has to come here too, and may be of a newer version.
    return new Response(null, { status: 302, headers: { Location: fileUrl(version), 'Cache-Control': 'no-store' } });
  },
};
