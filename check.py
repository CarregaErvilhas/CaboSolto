#!/usr/bin/env python3
"""Check the Caça aos Postos kit, or a site's copy of it.

  check.py                 the kit itself: files, CSP/ASCII guards, SHA256SUMS
  check.py --write-sums    rewrite SHA256SUMS after changing a file
  check.py --against DIR   compare a site's served copy with this kit
  check.py --client FILE…  check that a client only reads the game's list

DIR is the folder a site serves these files from:
DIR/volta.js, DIR/volta-ui.js, DIR/volta.css.

FILE is the code that shows the game somewhere else (an MCP server). Which places and
questions exist, their names and texts are decided once, in olh'o'posto's
/api/v1/missions: a client that reads what that list is made from is deciding again.

Stdlib only, so any consumer's CI can run it from the submodule.
"""
import hashlib
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent
FILES = ("volta.js", "volta-ui.js", "volta.css")
BANNED_JS_SINKS = re.compile(
    r"\b(innerHTML|outerHTML|insertAdjacentHTML|document\.write|eval)\b|\bnew\s+Function\b|\bFunction\s*\("
)
INLINE_STYLE_WRITE = re.compile(
    r"\.style\s*[.=]|setAttribute\s*\(\s*['\"]style['\"]"
)
# The files the list is made from. Joining them here is how each client got rules of its own.
SOURCES = re.compile(r"/api/v1/sites\b|\bconfirmar\.json\b|\bchargers\.json\b")
CLIENTS = ("volta.js", "volta-ui.js", "site/*.js", "android/core/src/main/**/*.kt", "android/app/src/main/**/*.kt")

errors = []


def err(msg):
    errors.append(msg)


def sha256(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def check_files():
    for f in FILES:
        path = ROOT / f
        if not path.is_file():
            err(f"{f}: missing")
            continue
        raw = path.read_bytes()
        if not raw.isascii():
            err(f"{f}: non-ASCII bytes")
        elif f.endswith(".js"):
            src = raw.decode("ascii")
            m_sink = BANNED_JS_SINKS.search(src)
            if m_sink:
                err(f"{f}: disallowed DOM/eval sink {m_sink.group(0)!r}")
            m_style = INLINE_STYLE_WRITE.search(src)
            if m_style:
                err(f"{f}: inline style write {m_style.group(0)!r} breaks strict style-src 'self' CSP")


def check_clients(paths):
    for path in paths:
        try:
            src = Path(path).read_text(encoding="utf-8")
        except (OSError, UnicodeDecodeError) as e:
            err(f"{path}: {e}")
            continue
        for n, line in enumerate(src.splitlines(), 1):
            m = SOURCES.search(line)
            if m:
                err(f"{path}:{n}: {m.group(0)}: read /api/v1/missions instead, and put the rule there")


def own_clients():
    found = []
    for pattern in CLIENTS:
        paths = sorted(ROOT.glob(pattern))
        if not paths:
            err(f"{pattern}: no such file to check")
        found += paths
    return found


def read_sums():
    sums = {}
    for line in (ROOT / "SHA256SUMS").read_text().splitlines():
        digest, name = line.split(None, 1)
        sums[name.lstrip("*")] = digest
    return sums


def check_sums():
    try:
        sums = read_sums()
    except (OSError, ValueError):
        err("SHA256SUMS: missing or malformed (run check.py --write-sums)")
        return
    for f in FILES:
        if f not in sums:
            err(f"SHA256SUMS: {f} not listed (run check.py --write-sums)")
        elif (ROOT / f).is_file() and sha256(ROOT / f) != sums[f]:
            err(f"SHA256SUMS: {f} changed (run check.py --write-sums)")
    for f in sums:
        if f not in FILES:
            err(f"SHA256SUMS: {f} listed but not shipped")


def write_sums():
    lines = [f"{sha256(ROOT / f)}  {f}" for f in sorted(FILES)]
    (ROOT / "SHA256SUMS").write_text("\n".join(lines) + "\n")


def has_symlink(root, rel):
    cur = root
    if cur.is_symlink():
        return cur
    for part in Path(rel).parts:
        cur = cur / part
        if cur.is_symlink():
            return cur
    return None


def against(target):
    target = Path(target)
    if target.is_symlink():
        err(f"{target}: must not be a symlink")
        return
    for f in FILES:
        copy = target / f
        link = has_symlink(target, f)
        if link is not None:
            err(f"{link}: must not be a symlink")
        elif not copy.is_file():
            err(f"{copy}: missing (copy {f} from CaboSolto)")
        elif sha256(copy) != sha256(ROOT / f):
            err(f"{copy}: differs from CaboSolto/{f}")


def main(argv):
    if argv == ["--write-sums"]:
        write_sums()
        return 0
    if len(argv) == 2 and argv[0] == "--against":
        check_sums()
        against(argv[1])
    elif len(argv) > 1 and argv[0] == "--client":
        check_clients(argv[1:])
    elif argv:
        print(__doc__.strip(), file=sys.stderr)
        return 2
    else:
        check_files()
        check_clients(own_clients())
        check_sums()
    for e in errors:
        print(f"error: {e}", file=sys.stderr)
    if not errors:
        print("ok")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
