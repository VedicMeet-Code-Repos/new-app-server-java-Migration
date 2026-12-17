#!/usr/bin/env python3
"""List every API call found in a React Native app and check it exists in Java (/v2 + path).
Read-only, no network. Acts as an APP-CALL PARITY GATE.

Usage:
  python3 tools/app_calls_gap.py <app src dir> <java src/main/java dir> [options]

Options:
  --allow FILE    Allow-list of app calls that intentionally have no Java /v2 route
                  (default: app_calls_allowed.txt next to this script). One
                  "METHOD /path" per line; '#' comment lines, blank lines and an
                  inline '# reason' after the path are ignored. Paths use the SAME
                  form this script prints under MISSING: no /v2 prefix, query
                  stripped, path params as {}.
  --no-fail       Report only; always exit 0 (the old behaviour).
  --strict-allow  Also fail if an allow-list entry is no longer a gap for THIS app
                  dir (now served by Java, a typo, or it belongs to the other app
                  repo). The one allow-list covers both app repos, so run this
                  per-repo only if you expect every entry to apply to this repo.
  --all           Also print every app-server call (present + missing).

Finds: axiosInstance.<m>('/path'), api.<m>(...), axios.<m>(`${API_URL}/path`),
fetch(`${API_URL}/path`, {method}). A call is PRESENT when (method, /v2+path) OR
(method, path) is a Java route; the second form covers app code that already
hardcodes the /v2 prefix (e.g. POST /v2/auth/send-otp -> Java POST /v2/auth/send-otp).
Calls to other hosts (CHAT_SOCKET_URI, https://...) are NOT app-server calls and are
listed separately, never gated.

Exit code: 0 when every missing call is allow-listed; 1 when a call is in neither
Java nor the allow-list (unless --no-fail). Use as an app-call parity gate."""
import re, os, sys

_args = sys.argv[1:]
_pos, _allow_file, _no_fail, _strict_allow, LIST_ALL = [], None, False, False, False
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
    elif a == '--all':
        LIST_ALL = True
    elif a.startswith('--'):
        sys.stderr.write('app_calls_gap.py: unknown option ' + a + '\n'); sys.exit(2)
    else:
        _pos.append(a)
    _i += 1
if len(_pos) < 2:
    sys.stderr.write('usage: app_calls_gap.py <app src dir> <java src/main/java dir> '
                     '[--allow FILE] [--no-fail] [--strict-allow] [--all]\n')
    sys.exit(2)
app_dir, java_dir = _pos[0], _pos[1]
if _allow_file is None:
    _allow_file = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'app_calls_allowed.txt')
norm = lambda p: re.sub(r'\$\{[^}]*\}|[:{][^/}]*\}?', '{}', p).split('?')[0].replace('//', '/').rstrip('/')
java = set()
for root, _, fs in os.walk(java_dir):
    for f in fs:
        if not f.endswith('.java'): continue
        s = open(os.path.join(root, f), encoding='utf8', errors='ignore').read()
        if '@RestController' not in s and '@Controller' not in s: continue
        s = re.sub(r'/\*.*?\*/', '', s, flags=re.S); s = re.sub(r'(?m)^\s*//.*$', '', s)
        m = re.search(r'@RequestMapping\(\s*(?:(?:value|path)\s*=\s*)?(\{[^}]*\}|"[^"]*")', s)
        bases = re.findall(r'"([^"]*)"', m.group(1)) if m else ['']
        for mm in re.finditer(r'@(Get|Post|Put|Delete|Patch)Mapping(?:\(\s*(?:(?:value|path)\s*=\s*)?(\{[^}]*\}|"[^"]*")?[^)]*\))?', s):
            subs = re.findall(r'"([^"]*)"', mm.group(2)) if mm.group(2) else ['']
            for b in bases:
                for sp in subs: java.add((mm.group(1).upper(), norm(b + sp)))
calls, other = set(), set()
pat_ax = re.compile(r"(?:axiosInstance|apiClient|api|axios)\.(get|post|put|delete|patch|head)\(\s*([`'\"])(.*?)\2", re.S)
pat_fetch = re.compile(r"fetch\(\s*([`'\"])(.*?)\1\s*(?:,\s*\{(.{0,300}?)\})?", re.S)
for root, ds, fs in os.walk(app_dir):
    ds[:] = [d for d in ds if d not in ('node_modules', '.git', 'android', 'ios')]
    for f in fs:
        if not f.endswith(('.js', '.jsx', '.ts', '.tsx')): continue
        p = os.path.join(root, f); s = open(p, encoding='utf8', errors='ignore').read()
        for m in pat_ax.finditer(s):
            meth, url = m.group(1).upper(), m.group(3)
            if url.startswith('http') or 'CHAT_SOCKET' in url or 'SOCKET_URI' in url: other.add((meth, url[:70], os.path.relpath(p, app_dir))); continue
            url = re.sub(r'^\$\{(API_URL|BASE_URL)\}', '', url)
            calls.add((meth, norm(url), os.path.relpath(p, app_dir)))
        for m in pat_fetch.finditer(s):
            url = m.group(2); opts = m.group(3) or ''
            mm = re.search(r"method\s*:\s*['\"](\w+)['\"]", opts); meth = (mm.group(1).upper() if mm else 'GET')
            if url.startswith('http') or 'CHAT_SOCKET' in url: other.add((meth, url[:70], os.path.relpath(p, app_dir))); continue
            url = re.sub(r'^\$\{(API_URL|BASE_URL)\}', '', url)
            calls.add((meth, norm(url), os.path.relpath(p, app_dir)))
def present(meth, path):
    # (method, /v2+path) is the normal case; (method, path) covers app code that
    # already hardcodes the /v2 Java prefix (e.g. POST /v2/auth/send-otp).
    return (meth, '/v2' + path) in java or (meth, path) in java

ok = [c for c in calls if present(c[0], c[1])]
miss = sorted(c for c in calls if not present(c[0], c[1]))
miss_keys = sorted({(m, p) for m, p, f in miss})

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
            sys.stderr.write('app_calls_gap.py: ignoring malformed allow line: ' + line + '\n'); continue
        pth = parts[1].split('#', 1)[0].strip()   # drop inline "# reason"
        if not pth:
            sys.stderr.write('app_calls_gap.py: ignoring allow line with no path: ' + line + '\n'); continue
        allow.add((parts[0].upper(), pth))
    return allow, True

allow, allow_found = load_allow(_allow_file)
allowed = [(m, p) for (m, p) in miss_keys if (m, p) in allow]
unaccounted = [(m, p) for (m, p) in miss_keys if (m, p) not in allow]
stale = sorted(e for e in allow if e not in set(miss_keys))

print(f"App-server calls found: {len(calls)}   present in Java: {len(ok)}   NOT in Java: {len(miss_keys)}")
for m, p, f in miss: print(f"  MISSING {m:6} {p}   ({f})")
if allow_found:
    print(f"\nAllow-list: {_allow_file} ({len(allow)} entries)")
else:
    print(f"\nAllow-list: {_allow_file} (NOT FOUND - every missing call counts as unaccounted)")
print(f"  intentionally not in Java (allow-listed): {len(allowed)}")
print(f"  UNACCOUNTED (no Java route, not allow-listed): {len(unaccounted)}")
if unaccounted:
    print("\nUNACCOUNTED app calls -> FAIL (port to Java, or add to app_calls_allowed.txt with a reason):")
    for m, p in unaccounted: print(f"  {m:6} {p}")
if _strict_allow and stale:
    print("\nAllow-list entries that are not a gap for this app dir (ported to Java, a typo, or the other app repo):")
    for m, p in stale: print(f"  {m:6} {p}")

print(f"\nOther-host calls (not app-server, FYI): {len(other)}")
for m, p, f in sorted(other): print(f"  {m:6} {p}   ({f})")
if LIST_ALL:
    print(f"\nAll app-server calls ({len(calls)}), PRESENT = (method,/v2+path or method,path) found in Java:")
    for m, p, f in sorted(calls, key=lambda c: (c[1], c[0])):
        tag = 'PRESENT' if present(m, p) else 'MISSING'
        print(f"  [{tag}] {m:6} {p}   ({f})")

fail = bool(unaccounted) or (_strict_allow and bool(stale))
if _no_fail:
    sys.exit(0)
sys.exit(1 if fail else 0)
