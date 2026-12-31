# AGENTS.md

**Cabo Solto** (*Caça aos Postos*, `#caçaaospostos`): standalone web app (`https://cabosolto.ocarroeletrico.com/`) and shared trip-planning engine (`volta.js`) for the O Carro Elétrico group's outdoor EV charger photo and verification game. `README.md` documents each file and how the site and MCP consumers work.

- **Language:** English for `README.md`, `AGENTS.md`, `CONTRIBUTING.md`, code comments, and commits. Site copy and UI strings are European Portuguese (`pt-PT`, current AO90 spelling, `MOBI.E`, `tensão`) and British English. Strings in `volta-ui.js` use ASCII escape sequences so the file stays pure ASCII.
- **Branding:** Primary name is **Cabo Solto** (`cabosolto.ocarroeletrico.com`); secondary slogan and hashtag are **Caça aos Postos** and `#caçaaospostos`. Follow `brand/VOZ.md`, `brand/DESIGN.md`, and `brand/MASCOTES.md`.
- **Ownership:** This repo owns the Cabo Solto site (`site/`, `scripts/build-site.py`) and the shared game engine/UI (`volta.js`, `volta-ui.js`, `volta.css`). MCP servers (`ohmigo-mcp`, `OlhaOPosto`) consume only `volta.js` via a pinned `cabosolto/` submodule at a `vX.Y.Z` tag. Postos PT (`nap-dashboard`) and olh'o'posto (`OlhaOPosto`) link and redirect to `https://cabosolto.ocarroeletrico.com/` instead of duplicating the UI.
- **Submodule `brand/`:** Pinned to a `CarregaErvilhas/Brand` `vX.Y.Z` tag, bumped weekly by Dependabot. Never edit `brand/` here. Run `git submodule update --init` in a fresh clone or worktree.
- **One list, no rules here:** the site, the Android app and the MCP servers read olh'o'posto's `GET /api/v1/missions` (`MISSIONS_URL`), which decides which places and questions exist, their names and texts. A client shows it as it is, and only leaves out what the person turned off. A new rule (a place to skip, a better name, a text) goes in olh'o'posto's `src/missions.ts`, never here. `check.py` fails when a client reads the files the list is made from, and the tests on `test/fixtures/missions.json` when one drops or changes anything. When the shape changes (`v`), release the readers first: they refuse a version they don't know.
- **Privacy invariant:** The starting point never leaves the user's device — never store it in `localStorage`, never put it in shared `#v1=...` links, and never send it to our servers. Only the user-chosen maps app receives it when opening a full route or return leg, and Nominatim only receives typed place names on submit (never coordinates). The streets under the trip come from the group's own `maptiles.ocarroeletrico.com`, in whole blocks about 15 km wide, never smaller (`site/streets.js`, as in the Android app): which blocks, and in how much detail, depends only on the blocks the trip touches. A request that depends on where in them it is, or on its exact width, would give the start away.
- **Strict CSP & ASCII:** `volta.js`, `volta-ui.js`, and `volta.css` stay strictly ASCII with English comments. No inline scripts, no inline styles, and zero HTML-string sinks (`innerHTML`, `outerHTML`, `insertAdjacentHTML`, `document.write`, `eval`, `Function`) anywhere in the site or engine so strict `script-src 'self'; style-src 'self'` CSP holds.
- **No build dependencies:** Plain ES modules targeting Node 24+ and modern browsers; Python stdlib only for `check.py` and `scripts/build-site.py`.
- **Android app (`android/`):** Prototype, and the one exception to "no build dependencies": Kotlin and Gradle, never part of the site build. `android/core` reads the list as `readMissions()` in `volta.js` does: both are tested on `test/fixtures/`, so change the two together. The position never leaves the phone: the map's streets are asked for in blocks about 15 km wide, never smaller. A merge that raises `appVersion` publishes a release, tagged `android-vX.Y.Z` by `android-release.yml`: never tag it by hand, nor as `vX.Y.Z`, which is the engine's; the signing key never enters the repo.
- **After any change:** Run:
  ```sh
  python3 check.py --write-sums   # if volta.js, volta-ui.js or volta.css changed
  python3 check.py
  node --test test/*.test.mjs
  python3 scripts/build-site.py --out _site --check
  python3 brand/check.py --against _site grupo install fonts vizinho
  python3 check.py --against _site
  ```
  CI runs the same checks.
- **Releases:** Ship engine changes to MCP consumers by tagging `vX.Y.Z` on `main` (Dependabot bumps consumer submodules between semver tags). The site deploys automatically on push to `main` via `.github/workflows/pages.yml`. The Android app is released by the merge that raises its `appVersion`. Tagging and merging are the maintainer's call.
- **Contributions:** Commits require `git commit -s` (DCO). Merges are by PR into a protected `main` (squash or rebase only).
- **Public repo hygiene:** No IPs, cloud resource IDs, personal emails, cloud account/org names, people's names, or dates of our own changes (except `.github/CODEOWNERS`, public GitHub org URLs, and the credit a licence or permission requires: the footer credit to Alexandre Moleiro's uMap).
