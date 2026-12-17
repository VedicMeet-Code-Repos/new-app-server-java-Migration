#!/usr/bin/env python3
"""Compare Node routes with Java routes. Read-only, no network.

Usage:
  python3 route_gap.py <node rest-apis dir> <java src/main/java dir> [options]

Options:
  --allow FILE    Allow-list of Node routes that intentionally stay on Node
                  (default: route_gap_allowed.txt next to this script). One
                  "METHOD /path" per line; '#' comments and blank lines ignored.
                  Paths use the SAME form this script prints: no /v2 prefix,
                  Node path as-is, path params shown as {} (e.g. /updates/checksum/{}).
  --no-fail       Report only; always exit 0 (the old behaviour).
  --strict-allow  Also fail if an allow-list entry is no longer a gap (the route
                  now has a Java equivalent, or the line is a typo).
  --user-facing   Accepted for backward compatibility (no-op).

Treats Node /user/x and /v1/user/x as the same route. Java route = /v2 + Node path.
Exit code: 0 when every gap is allow-listed; 1 when an un-allow-listed Node route
has no Java equivalent (unless --no-fail). Use as a route-parity gate."""
import re, os, sys

_args = sys.argv[1:]
_pos, _allow_file, _no_fail, _strict_allow = [], None, False, False
_i = 0
while _i < len(_args):
    a = _args[_i]
    if a == '--allow':
        _i += 1
        _allow_file = _args[_i] if _i < len(_args) else None
    elif a.startswith('--allow='):
        _allow_file = a.split('=', 1)[1]
    elif a in ('--no-fail', '--list-only'):
        _no_fail = True
    elif a == '--strict-allow':
        _strict_allow = True
    elif a == '--user-facing':
        pass
    elif a.startswith('--'):
        sys.stderr.write('route_gap.py: unknown option ' + a + '\n'); sys.exit(2)
    else:
        _pos.append(a)
    _i += 1
if len(_pos) < 2:
    sys.stderr.write('usage: route_gap.py <node rest-apis dir> <java src/main/java dir> '
                     '[--allow FILE] [--no-fail] [--strict-allow]\n')
    sys.exit(2)
node_dir, java_dir = _pos[0], _pos[1]
if _allow_file is None:
    _allow_file = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'route_gap_allowed.txt')
norm = lambda p: re.sub(r'[:{][^/}]*\}?', '{}', p).replace('//', '/').rstrip('/')

def resolve(cur, rel):
    p = os.path.normpath(os.path.join(os.path.dirname(cur), rel))
    for c in (p + '.js', os.path.join(p, 'index.js'), p):
        if os.path.isfile(c): return c

routes, seen = set(), set()
def walk(f, prefix, depth=0):
    if (f, prefix) in seen or depth > 6: return
    seen.add((f, prefix))
    s = open(f, encoding='utf8', errors='ignore').read()
    s = re.sub(r'/\*.*?\*/', '', s, flags=re.S)
    s = re.sub(r'(?m)^\s*//.*$', '', s)
    var = {m.group(1): m.group(2) for m in re.finditer(r"(?:const|let|var)\s+(\w+)\s*=\s*require\(['\"](\.[^'\"]+)['\"]\)", s)}
    for m in re.finditer(r"router\.(get|post|put|delete|patch)\(\s*['\"]([^'\"]*)['\"]", s):
        routes.add((m.group(1).upper(), norm(prefix + m.group(2))))
    for m in re.finditer(r"router\.use\(\s*['\"]([^'\"]+)['\"]\s*,([^;]*)\)\s*;", s):
        sub, args = m.group(1), m.group(2)
        r = re.search(r"require\(['\"](\.[^'\"]+)['\"]\)", args)
        t = resolve(f, r.group(1)) if r else None
        if not t:
            for v, rel in var.items():
                if re.search(r'\b' + v + r'\b', args): t = resolve(f, rel)
        if t: walk(t, prefix + sub, depth + 1)
walk(os.path.join(node_dir, 'index.js'), '')

java = set()
for root, _, fs in os.walk(java_dir):
    for f in fs:
        if not f.endswith('.java'): continue
        s = open(os.path.join(root, f), encoding='utf8', errors='ignore').read()
        if '@RestController' not in s and '@Controller' not in s: continue
        s = re.sub(r'/\*.*?\*/', '', s, flags=re.S)
        s = re.sub(r'(?m)^\s*//.*$', '', s)
        m = re.search(r'@RequestMapping\(\s*(?:(?:value|path)\s*=\s*)?(\{[^}]*\}|"[^"]*")', s)
        bases = re.findall(r'"([^"]*)"', m.group(1)) if m else ['']
        for mm in re.finditer(r'@(Get|Post|Put|Delete|Patch)Mapping(?:\(\s*(?:(?:value|path)\s*=\s*)?(\{[^}]*\}|"[^"]*")?[^)]*\))?', s):
            subs = re.findall(r'"([^"]*)"', mm.group(2)) if mm.group(2) else ['']
            for b in bases:
                for sp in subs:
                    java.add((mm.group(1).upper(), norm(b + sp)))

skip = ('/admin', '/webhook', '/migrations', '/payment/internal', '/api/wallet', '/notification-open-routes')
gaps = []
for m, p in sorted(routes, key=lambda x: x[1]):
    if p.startswith(skip): continue
    alts = [p]
    if p.startswith('/user/'): alts.append('/v1' + p)
    if p.startswith('/v1/user/'): alts.append(p[3:])
    if not any((m, '/v2' + a) in java for a in alts): gaps.append((m, p))
# fold /user and /v1/user duplicates
seen_k, out = set(), []
for m, p in gaps:
    k = (m, p[3:] if p.startswith('/v1/user/') else p)
    if k in seen_k: continue
    seen_k.add(k); out.append((m, k[1]))
def load_allow(path):
    allow = set()
    if not path or not os.path.isfile(path):
        return allow, False
    for line in open(path, encoding='utf8', errors='ignore'):
        line = line.strip()
        if not line or line.startswith('#'):
            continue
        parts = line.split(None, 1)
        if len(parts) != 2:
            sys.stderr.write('route_gap.py: ignoring malformed allow line: ' + line + '\n')
            continue
        allow.add((parts[0].upper(), parts[1].strip()))
    return allow, True

allow, allow_found = load_allow(_allow_file)
out_set = set(out)
allowed = [(m, p) for (m, p) in out if (m, p) in allow]
unaccounted = [(m, p) for (m, p) in out if (m, p) not in allow]
stale = sorted(e for e in allow if e not in out_set)

print(f"Node routes (excl. admin/webhook/internal): {len([1 for m,p in routes if not p.startswith(skip)])}")
print(f"Java routes: {len(java)}")
print(f"Node routes with NO Java equivalent: {len(out)}")
if allow_found:
    print(f"Allow-list: {_allow_file} ({len(allow)} entries)")
else:
    print(f"Allow-list: {_allow_file} (NOT FOUND - every gap counts as unaccounted)")
print(f"  intentionally on Node (allow-listed): {len(allowed)}")
print(f"  UNACCOUNTED (no Java route, not allow-listed): {len(unaccounted)}")

if allowed:
    print("\nIntentionally stays on Node (allow-listed):")
    for m, p in allowed: print(f"  {m:6} {p}")
if unaccounted:
    print("\nUNACCOUNTED gaps -> FAIL (port to Java, or add to route_gap_allowed.txt with a reason):")
    for m, p in unaccounted: print(f"  {m:6} {p}")
if stale:
    print("\nAllow-list entries that are no longer gaps (ported to Java, or a typo):")
    for m, p in stale: print(f"  {m:6} {p}")

fail = bool(unaccounted) or (_strict_allow and bool(stale))
if _no_fail:
    sys.exit(0)
sys.exit(1 if fail else 0)
