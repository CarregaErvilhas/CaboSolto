# Contributing to Caça aos Postos (CAP)

Thanks for contributing. There is no CLA: you keep copyright to your work and sign off each commit under the Developer Certificate of Origin.

## Scope

This repository owns the shared engine (`volta.js`), page widget (`volta-ui.js`), stylesheet (`volta.css`), checksums (`SHA256SUMS`), verifier (`check.py`), and tests (`test/`) for the O Carro Elétrico group's Caça aos Postos game.

- Use English for `README.md`, `AGENTS.md`, `CONTRIBUTING.md`, code comments, and commit messages.
- Keep `volta.js`, `volta-ui.js`, and `volta.css` strictly ASCII with English comments, with zero inline style writes and zero HTML-string sinks.

## Sign-off (DCO)

Every commit must carry a `Signed-off-by` line (`git commit -s`), certifying the [Developer Certificate of Origin](DCO):

```sh
git commit -s -m "fix(volta): preserve shared link state"
```

The name and email must match the commit author. CI (`dco.yml`) rejects PRs with unsigned commits.

## Licence

All code, tests, and documentation in this repository are licensed under [MIT](LICENSE).

## Checks

After any change to a shipped file, regenerate `SHA256SUMS` and run both checks before opening a PR:

```sh
python3 check.py --write-sums
python3 check.py
node --test test/*.test.mjs
```

`checks.yml` runs the same commands on every PR.

## Review

All changes go through a PR reviewed by CODEOWNERS. Merges into `main` are squash or rebase only; releases are tagged `vX.Y.Z` by the maintainer.
