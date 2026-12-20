# AGENTS.md

Shared engine, page widget, and styles for **Caça aos Postos** ("Volta"), the O Carro Elétrico group's trip game for EV charger photos and on-the-ground verification. `README.md` documents each file and how sites and MCP servers consume it.

- **Language:** English for `README.md`, `AGENTS.md`, `CONTRIBUTING.md`, code comments, and commits. User-facing copy in `volta-ui.js` is European Portuguese (`pt-PT`, current AO90 spelling, `MOBI.E`, `tensão`) and British English, written as ASCII escape sequences so the file stays pure ASCII.
- **Ownership:** This repo is the single source of truth for `volta.js`, `volta-ui.js`, and `volta.css`. Consumers (`nap-dashboard`, `OlhaOPosto`, `ohmigo-mcp`) never edit their copies; they pin this repo as a `cap/` submodule at a `vX.Y.Z` tag and bump the pointer when a release ships.
- **Data contracts:** `volta.js` reads olh'o'posto `/api/v1/sites` (`SITES_URL`) and Postos PT `data/confirmar.json` (`CONFIRM_URL`) by position and field name. A format change in either feed must land here first (and release) before breaking consumers.
- **Privacy invariant:** The starting point never leaves the user's device — never store it in `localStorage`, never put it in shared `#v1=...` links, and never send it to our servers. Only the user-chosen maps app receives it when opening a full route or return leg.
- **Strict CSP & ASCII:** `volta.js`, `volta-ui.js`, and `volta.css` stay strictly ASCII with English comments, byte-identical to what every site serves. `volta.js` and `volta-ui.js` must contain zero inline style writes and zero HTML-string sinks (`innerHTML`, `outerHTML`, `insertAdjacentHTML`, `document.write`, `eval`, `Function`) so they run under strict `script-src 'self'; style-src 'self'` CSPs.
- **No build step:** Plain ES modules targeting Node 24+ and modern browsers, with zero runtime dependencies. `check.py` uses Python stdlib only so any consumer's CI can run it directly from the submodule.
- **After any change:** Run `python3 check.py --write-sums`, then `python3 check.py` and `node --test test/*.test.mjs`. CI runs the same checks.
- **Releases:** Ship changes by tagging `vX.Y.Z` on `main` (Dependabot bumps consumer submodules between semver tags; untagged commits never reach consumers). Tagging and merging are the maintainer's call.
- **Contributions:** Commits require `git commit -s` (DCO). Merges are by PR into a protected `main` (squash or rebase only).
- **Public repo hygiene:** No IPs, cloud resource IDs, personal emails, cloud account/org names, people's names, or dates of our own changes (except `.github/CODEOWNERS`, public GitHub org URLs, and the credit a licence or permission requires: `LEAD_CREDIT` in `volta.js`).
