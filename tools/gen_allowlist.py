#!/usr/bin/env python3
"""gen_allowlist.py - generate the nginx strangler allow-list from gateway/routes.md.

Only the TICKED rows of the per-endpoint parity table become ``1`` in the
``map $uri $vm_java_allowed { ... }`` block of ``gateway/nginx-allowlist.conf``.
Everything else stays on Node. The Java ``/v2/health`` infra route is always on.

Usage
-----
    python tools/gen_allowlist.py                      # preview block to stdout
    python tools/gen_allowlist.py --in-place           # rewrite the conf marker block
    python tools/gen_allowlist.py --disable-all --in-place   # rollback: infra only
    python tools/gen_allowlist.py --disable /v1/foo --in-place  # one route -> Node
    python tools/gen_allowlist.py --out some.conf      # write just the block

A row counts as "ticked" when its *Diff clean* cell contains one of the tick
markers (x, X, checkmarks, or a ticked box). An empty box or blank cell is NOT
ticked, so the current all-unticked gateway/routes.md yields zero app routes -
exactly matching the "0 application routes diff-verified" state.

Paths are read from the back-ticked tokens in the Endpoint cell. A leading HTTP
method is stripped. A short single-segment token such as the ``/count`` in
``GET /v1/notification`` (+ ``/count``) is treated as a sibling of the primary
path (-> ``/v1/notification/count``). Always eyeball the generated block before
reloading nginx.
"""
from __future__ import annotations

import argparse
import os
import re
import sys

# Unambiguous "ticked" glyphs (unicode-escaped so this file stays pure ASCII):
#   U+2713 check  U+2714 heavy check  U+2611 ballot-with-check  U+2705 white-heavy-check
TICK_GLYPHS = ("\u2713", "\u2714", "\u2611", "\u2705")
METHODS = ("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS")

BEGIN_MARKER = "# >>> BEGIN GENERATED ALLOW-LIST"
END_MARKER = "# <<< END GENERATED ALLOW-LIST"

# Always-on infra route (Java /v2/health). Never gated by ticks; survives
# --disable-all so health checks keep working during a rollback.
INFRA = [("~^/api/health$", "infra: Java /v2/health - always on (not an app route)")]


def repo_root() -> str:
    """Repo root = parent of the tools/ dir that holds this script."""
    return os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def is_ticked(cell: str) -> bool:
    """True when the Diff-clean cell carries a real tick (not an empty box).

    Robust against substring false positives: the words that may sit next to a
    box in that column ("write check", "money") must NOT count as ticked, and a
    word like "fixed" must not trip the bare-x check.
    """
    c = cell.strip()
    if not c:
        return False
    if any(g in c for g in TICK_GLYPHS):           # check / ballot-box glyphs
        return True
    if re.search(r"\[\s*[xX]\s*\]", c):            # [x] / [X] checkbox
        return True
    if re.search(r"(?<![A-Za-z])[xX](?![A-Za-z])", c):  # standalone x / X token
        return True
    return False


def extract_paths(endpoint_cell: str) -> list[str]:
    """Pull absolute /api-relative paths out of the back-ticked Endpoint cell."""
    tokens = re.findall(r"`([^`]+)`", endpoint_cell)
    out: list[str] = []
    primary: str | None = None
    for raw in tokens:
        tok = raw.strip()
        parts = tok.split()
        if parts and parts[0].upper() in METHODS:
            parts = parts[1:]
        if not parts:
            continue
        tok = parts[0].rstrip(".,;:")  # first chunk only; drop trailing punctuation
        if not tok.startswith("/"):
            continue
        # A short single-segment sibling (e.g. "/count") hangs off the primary.
        if primary is not None and tok.count("/") == 1 and not tok.startswith(primary):
            out.append(primary + tok)
            continue
        out.append(tok)
        if primary is None:
            primary = tok
    return out


def to_regex(path: str) -> str:
    """Anchor an /api path as an exact-match nginx location regex."""
    # re.escape leaves '/', '-' and '_' untouched on Py3.7+, so the output stays
    # readable while still escaping any genuine regex metacharacters.
    return "~^/api" + re.escape(path) + "$"


def normalize_path(p: str) -> str:
    """Normalize an /api-relative path for single-route disable matching.

    Accepts ``/v1/foo``, ``v1/foo`` or ``/api/v1/foo`` and returns ``/v1/foo``.
    """
    p = p.strip()
    if not p:
        return ""
    if p.startswith("/api/"):
        p = p[len("/api"):]
    if not p.startswith("/"):
        p = "/" + p
    return p.rstrip("/") or "/"


def load_disabled_file(path: str) -> list[str]:
    """Read persistent single-route disables (one /api path per line, # comments)."""
    out: list[str] = []
    if not os.path.exists(path):
        return out
    with open(path, encoding="utf-8") as fh:
        for line in fh:
            s = line.split("#", 1)[0].strip()
            if s:
                out.append(s)
    return out


def parse_rows(signoff_path: str) -> list[tuple[str, str]]:
    """Return (endpoint_cell, diff_clean_cell) for each per-endpoint table row."""
    rows: list[tuple[str, str]] = []
    state = "search"  # search -> sep -> rows
    with open(signoff_path, encoding="utf-8") as fh:
        lines = fh.read().splitlines()
    for line in lines:
        s = line.strip()
        is_row = s.startswith("|")
        if state == "search":
            if is_row:
                cells = [c.strip() for c in s.strip("|").split("|")]
                low = [c.lower() for c in cells]
                if "endpoint" in low and any("diff" in c for c in low):
                    state = "sep"
            continue
        if state == "sep":
            state = "rows"  # the current line is the |---|---| separator; skip it
            continue
        # state == "rows"
        if not is_row:
            break  # table ended
        cells = [c.strip() for c in s.strip("|").split("|")]
        if set("".join(cells)) <= set("-: "):
            continue  # a stray separator row
        if len(cells) >= 2:
            rows.append((cells[0], cells[1]))
    return rows


def generate(signoff_path: str, disable_all: bool,
             disabled: list[str] | None = None) -> list[tuple[str, str]]:
    """Build the ordered (regex, comment) entry list for the allow-list map.

    ``disabled`` holds /api paths that must stay on Node even when ticked
    (single-route rollback); they are dropped before the map is built.
    """
    entries = list(INFRA)
    if disable_all:
        return entries
    disabled_set = {normalize_path(d) for d in (disabled or []) if normalize_path(d)}
    seen = {rgx for rgx, _ in entries}
    for endpoint_cell, diff_cell in parse_rows(signoff_path):
        if not is_ticked(diff_cell):
            continue
        for path in extract_paths(endpoint_cell):
            if normalize_path(path) in disabled_set:
                continue  # forced back to Node via --disable / allowlist_disabled.txt
            rgx = to_regex(path)
            if rgx in seen:
                continue
            seen.add(rgx)
            entries.append((rgx, path))
    return entries


def build_block(entries: list[tuple[str, str]]) -> str:
    """Render the ``map $uri $vm_java_allowed { ... }`` block (markers excluded)."""
    width = max([len(r) for r, _ in entries] + [len("default")])
    out = ["map $uri $vm_java_allowed {", "    %s  0;" % "default".ljust(width)]
    for rgx, comment in entries:
        tail = "   # %s" % comment if comment else ""
        out.append("    %s  1;%s" % (rgx.ljust(width), tail))
    out.append("}")
    return "\n".join(out)


def rewrite_conf(conf_path: str, block: str) -> None:
    """Replace the content between the BEGIN/END markers, keeping the markers."""
    with open(conf_path, encoding="utf-8") as fh:
        lines = fh.read().splitlines()
    begin = end = None
    for i, line in enumerate(lines):
        if BEGIN_MARKER in line:
            begin = i
        elif END_MARKER in line:
            end = i
            break
    if begin is None or end is None or end <= begin:
        sys.exit("gen_allowlist: BEGIN/END markers not found in %s" % conf_path)
    new_lines = lines[: begin + 1] + block.splitlines() + lines[end:]
    with open(conf_path, "w", encoding="utf-8", newline="\n") as fh:
        fh.write("\n".join(new_lines) + "\n")


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__,
                                 formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--signoff", default=os.path.join(repo_root(), "gateway", "routes.md"),
                    help="path to the route list (default: gateway/routes.md)")
    ap.add_argument("--conf", default=os.path.join(repo_root(), "gateway", "nginx-allowlist.conf"),
                    help="path to nginx-allowlist.conf (default: repo gateway/)")
    ap.add_argument("--in-place", action="store_true",
                    help="rewrite the allow-list marker block inside --conf")
    ap.add_argument("--out", help="write just the generated block to this file")
    ap.add_argument("--disable-all", action="store_true",
                    help="rollback: emit infra-only (ignore all ticks)")
    ap.add_argument("--disable", action="append", default=[], metavar="PATH",
                    help="force a single /api path back to Node even if ticked "
                         "(repeatable). Make it sticky by adding the path to "
                         "tools/allowlist_disabled.txt.")
    ap.add_argument("--disabled-file",
                    default=os.path.join(repo_root(), "tools", "allowlist_disabled.txt"),
                    help="persistent single-route disable list (default: tools/)")
    args = ap.parse_args(argv)

    if not os.path.exists(args.signoff):
        sys.exit("gen_allowlist: sign-off file not found: %s" % args.signoff)

    disabled = load_disabled_file(args.disabled_file) + list(args.disable)
    entries = generate(args.signoff, args.disable_all, disabled)
    block = build_block(entries)
    n_app = len(entries) - len(INFRA)
    dis_note = (" (%d route(s) forced to Node)" % len(disabled)) if disabled and not args.disable_all else ""

    if args.in_place:
        rewrite_conf(args.conf, block)
        sys.stderr.write("[gen_allowlist] %d app route(s) + %d infra -> %s%s\n"
                         % (n_app, len(INFRA), args.conf, dis_note))
    elif args.out:
        with open(args.out, "w", encoding="utf-8", newline="\n") as fh:
            fh.write(block + "\n")
        sys.stderr.write("[gen_allowlist] %d app route(s) -> %s%s\n" % (n_app, args.out, dis_note))
    else:
        print(block)
        sys.stderr.write("[gen_allowlist] %d app route(s) ticked + %d infra%s\n"
                         % (n_app, len(INFRA), dis_note))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
