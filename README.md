# Caça aos Postos (CAP)

Shared code for **Caça aos Postos** ("Volta"), the O Carro Elétrico group's outdoor trip game: give a starting point, a way of travelling, and a time budget, and get a round trip over EV charging locations that need a photo on [olh'o'posto](https://olhaoposto.ocarroeletrico.com/) or an answer on [Postos PT](https://postos.ocarroeletrico.com/).

One copy lives here; each web site serves its own copy from its own origin so strict same-origin CSPs hold with no build step, and MCP servers import the engine directly from the submodule.

## The files

| Path | What | Used by |
| --- | --- | --- |
| `volta.js` | Pure ES-module engine (no DOM, no network, no storage): mission merging, route planning, link encoding/decoding, maps links, and MCP answer formatting | `nap-dashboard`, `OlhaOPosto` (page and MCP), `ohmigo-mcp` (MCP) |
| `volta-ui.js` | Page widget (`mount(root, { lang, geocode, sitesUrl, confirmUrl, load })`): form, stop-by-stop list, map-app selector, progress marks, and shareable `#v1=...` links | `nap-dashboard`, `OlhaOPosto` |
| `volta.css` | Styles for `volta-ui.js`, built on each site's own CSS theme tokens with fallbacks | `nap-dashboard`, `OlhaOPosto` |
| `SHA256SUMS` | SHA-256 digests of the three shipped files | `check.py` |
| `check.py` | Stdlib-only verifier for this repo or a consumer's served copy (`--against <dir>`) | CI here and in each consumer |
| `test/` | Node test suite (`volta.test.mjs`, `volta-ui.test.mjs`, and minimal fake DOM `dom.mjs`) | CI here |

## How a consumer uses it

1. Add this repo as a git submodule at `cap/`, and add a `gitsubmodule` entry in `.github/dependabot.yml`.
2. **Web sites** (`nap-dashboard`, `OlhaOPosto`): copy `volta.js`, `volta-ui.js`, and `volta.css` from `cap/` into the served directory (at build/deploy time or committed) and include both `https://olhaoposto.ocarroeletrico.com` and `https://postos.ocarroeletrico.com` in the page's `connect-src` CSP.
3. **CI verification** (web sites): check out with submodules and run:

   ```sh
   python3 cap/check.py --against <served dir>
   ```

   It fails on any missing, symlinked, or modified file.
4. **MCP servers** (`OlhaOPosto`, `ohmigo-mcp`): import directly from `cap/volta.js`.

## Releases

A release is a `vX.Y.Z` tag on `main`. Dependabot's `gitsubmodule` updater proposes the newest semver tag on the tracked branch, so consumer update PRs move only between releases.

- Major: removing/renaming a shipped file or a breaking change to `volta.js` / `volta-ui.js` exports.
- Minor: new features or backwards-compatible options.
- Patch: bug fixes, copy fixes, and styling fixes.

## Changing something

1. Edit the files and update tests in `test/`.
2. Regenerate checksums and run all checks:

   ```sh
   python3 check.py --write-sums
   python3 check.py
   node --test test/*.test.mjs
   ```

3. Commit with `git commit -s` (see [Contributing](#contributing)).

`volta.js`, `volta-ui.js`, and `volta.css` stay ASCII with English comments so they are byte-identical on every site. `volta.js` and `volta-ui.js` use zero inline styles and zero HTML-string sinks to stay compatible with strict same-origin CSPs.

## Licence

[MIT](LICENSE).

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md). Every commit carries a `Signed-off-by` line ([Developer Certificate of Origin](DCO)); `git commit -s` adds it. CI checks it with the group's shared DCO workflow.
