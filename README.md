# Cabo Solto — Caça aos Postos

**Cabo Solto** (*Caça aos Postos*, `#caçaaospostos`) is the O Carro Elétrico group's outdoor trip game: give a starting point, a way of travelling, and a time budget, and get a round trip over EV charging locations in Portugal that need a photo on [olh'o'posto](https://olhaoposto.ocarroeletrico.com/) or an answer on [Postos PT](https://postos.ocarroeletrico.com/).

- **Website:** [https://cabosolto.ocarroeletrico.com/](https://cabosolto.ocarroeletrico.com/) (PT at `/`, EN at `/en/`, hosted on GitHub Pages)
- **Shared engine:** `volta.js` is consumed directly by the MCP servers of [ohmigo](https://github.com/CarregaErvilhas/ohmigo-mcp) and [olh'o'posto](https://github.com/CarregaErvilhas/OlhaOPosto) via a pinned `cabosolto/` git submodule.

## The files

| Path | What | Used by |
| --- | --- | --- |
| `volta.js` | Pure ES-module engine (no DOM, no network, no storage): reading the list of missions, route planning, link encoding/decoding, maps links, and MCP answer formatting | This site, `OlhaOPosto` MCP, `ohmigo-mcp` |
| `volta-ui.js` | Page widget (`mount(root, { lang, geocode, streets, wantsStreets, load })`): form, the trip on the map, stop-by-stop list, map-app selector, progress marks, and shareable `#v1=...` links | This site |
| `volta.css` | Styles for `volta-ui.js`, using theme CSS custom properties | This site |
| `site/` | Static site assets (`site.css`, `boot.js`, `app.js`, `nominatim.js`, `streets.js`, `site.webmanifest`, `CNAME`, `robots.txt`, `llms.txt`, the `og-*.png` link-preview images, the `android-*.webp` screenshots of the app, `.well-known/assetlinks.json`, which lets the app open the links of shared trips, and the IndexNow key file) | GitHub Pages build |
| `scripts/build-site.py` | Stdlib-only static site generator (builds PT/EN pages, the Android app's install page (`/android/`), group page from `brand/group.json`, `sitemap.xml`, and validates strict CSP) | CI and Pages deploy |
| `scripts/make-og-image.py` | Draws `site/og-pt.png` and `site/og-en.png` with a local Chromium. Run by hand when the mascot or the text changes | Nobody at build time |
| `android/` | Prototype Android app: silent alerts for places ahead that need a photo or an answer, the round trip as on the site, and sending photos and answers to olh'o'posto. Its own Gradle build, see [`android/README.md`](android/README.md) | People who install the APK |
| `workers/download/` | Cloudflare Worker behind `download.ocarroeletrico.com`: counts the downloads of the Android app and sends them on to the GitHub release. See [its README](workers/download/README.md) | The install page and the app's updates |
| `brand/` | Git submodule of [CarregaErvilhas/Brand](https://github.com/CarregaErvilhas/Brand) (Nunito font, group data, mascots, `install.js`, `vizinho.js`) | Site build |
| `SHA256SUMS` | SHA-256 digests of `volta.js`, `volta-ui.js`, and `volta.css` | `check.py` |
| `check.py` | Stdlib-only verifier for the kit, a built site (`--against <dir>`) or the code that shows the game elsewhere (`--client <file>…`) | CI here and in the MCP consumers |
| `test/` | Node test suite (`volta.test.mjs`, `volta-ui.test.mjs`, `trips.test.mjs`, `streets.test.mjs`, `nominatim.test.mjs`, fake DOM `dom.mjs`). `fixtures/missions.json` is a list with what a client might be tempted to leave out or rename: every reader is tested on it. `fixtures/trips.json` has trips, links and typed starts with what `volta.js` and the page answer to each: the Android app's Kotlin has to give the same. `node test/make-trips.mjs` writes it again when the engine changes on purpose | CI, the Android app's tests and the MCP consumers |

## Local development & checks

```sh
git submodule update --init
python3 check.py
node --test test/*.test.mjs
python3 scripts/build-site.py --out _site --check
python3 brand/check.py --against _site grupo install fonts vizinho
python3 check.py --against _site
```

When changing `volta.js`, `volta-ui.js`, or `volta.css`, regenerate checksums first with `python3 check.py --write-sums`.

## Where the data comes from

olh'o'posto's [`GET /api/v1/missions`](https://olhaoposto.ocarroeletrico.com/api/v1/missions) is the only source: every place that needs a photo or an answer, with its name, its questions, what to tell whoever answers and whom to credit. Nothing here, on the web or on Android, leaves a place out, joins two or changes a text, beyond what the person turns off. A new rule goes in olh'o'posto.

## The map of the trip

`site/streets.js` reads roads, water, green areas and place names from the group's own basemap (`maptiles.ocarroeletrico.com`, one PMTiles file made by Postos PT from OpenStreetMap and Protomaps), and `volta-ui.js` draws them in the SVG of the trip. There is no map library: it is the web's version of the Android app's `Streets.kt`. No one outside the group gets a request, so OpenStreetMap's tile usage policy does not apply; its credit does, and is under the map.

- **Asked for by area.** Whole blocks about 15 km wide, or wider for a longer trip, so the server cannot tell where in them the trip starts. A trip across an edge asks for both sides, as in the Android app, which says that it is near that edge; one that only comes close does not, and the map's margin past the edge stays empty. How much detail also depends only on the blocks. A trip within one or two of them costs 1 to 2.4 MB in Lisbon or Porto, elsewhere far less.
- **Without them, the sketch.** Offline, in an old browser or out of the file's area, the trip shows as it did before. With data saver on (where the browser says so) or in forced colours, they are not even asked for. The streets are tried again when the connection comes back.
- **Straight lines.** The way between stops is as the crow flies, and the page says so. The maps app finds the way.

## How MCP consumers use `volta.js`

1. Add this repo as a git submodule at `cabosolto/`, and include `gitsubmodule` in `.github/dependabot.yml`.
2. Import directly from `cabosolto/volta.js` (`readMissions`, `plan`, `tripAnswer`, `LIMITS`, `MISSIONS_URL`), and show the places as `readMissions` gives them.
3. Pass `page: 'https://cabosolto.ocarroeletrico.com/'` (or `/en/` for English) to `tripAnswer`.
4. In CI, run `python3 cabosolto/check.py --client <the files that import it>`, and test the tool on `cabosolto/test/fixtures/missions.json`: every id, name and text must come out unchanged.

## Releases & Deployment

- **Website:** deploys automatically to GitHub Pages on push to `main` (`.github/workflows/pages.yml`). One-time setup: GitHub Pages source "GitHub Actions", custom domain `cabosolto.ocarroeletrico.com` (CNAME to `carregaervilhas.github.io`). After each push deploy, the `indexnow` job submits the sitemap with the group's shared workflow (see the README of [CarregaErvilhas/.github](https://github.com/CarregaErvilhas/.github)).
- **Android app:** a merge that raises `appVersion` is a release. `android-release.yml` tags it `android-vX.Y.Z` and publishes the signed APK as a GitHub release (see [`android/README.md`](android/README.md)).
- **Download address:** the Worker in `workers/download/` is deployed separately, and has to be live before anything that points to it. See [its README](workers/download/README.md).
- **Engine releases:** tag `vX.Y.Z` on `main`. Dependabot proposes new semver tags weekly to MCP consumers.

## Licence & Contributing

Code, tests, and documentation are licensed under [MIT](LICENSE). See [CONTRIBUTING.md](CONTRIBUTING.md); every commit carries a DCO `Signed-off-by` line (`git commit -s`).
