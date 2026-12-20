# Contributing to Cabo Solto (Caça aos Postos)

Thanks for contributing. There is no CLA: you keep copyright to your work and sign off each commit under the Developer Certificate of Origin.

## Scope

This repository owns the **Cabo Solto** (*Caça aos Postos*) website (`site/`, `scripts/build-site.py`) and shared trip-planning engine (`volta.js`, `volta-ui.js`, `volta.css`, `check.py`, `SHA256SUMS`, `test/`).

- Use English for `README.md`, `AGENTS.md`, `CONTRIBUTING.md`, code comments, and commit messages.
- Use European Portuguese (`pt-PT`, AO90) and British English for site copy and UI strings.
- Keep `volta.js`, `volta-ui.js`, and `volta.css` strictly ASCII with English comments, with zero inline style writes and zero HTML-string sinks.

## Sign-off (DCO)

Every commit must carry a `Signed-off-by` line (`git commit -s`), certifying the [Developer Certificate of Origin](DCO):

```sh
git commit -s -m "fix(volta): preserve shared link state"
```

The name and email must match the commit author. CI (`dco.yml`) rejects PRs with unsigned commits.

## Checks

Before opening a PR, run:

```sh
python3 check.py --write-sums   # when volta.js, volta-ui.js or volta.css changed
python3 check.py
node --test test/*.test.mjs
python3 scripts/build-site.py --out _site --check
python3 brand/check.py --against _site grupo install fonts vizinho
python3 check.py --against _site
```

## Review

All changes go through a PR reviewed by CODEOWNERS. Merges into `main` are squash or rebase only; engine releases are tagged `vX.Y.Z` by the maintainer.
