# VedicMeet strangler gateway

`nginx-allowlist.conf` is the **single server-side control point** for the Node→Java
migration. The mobile apps and website talk only to this gateway; it decides, per
request, whether Node (the source of truth) or Java (the shadow) answers.

> **The apps' base URL must point at this gateway's hostname, never at Java
> directly.** Java (`${JAVA_HOST}:8081`) has no public ingress. Every Node‑vs‑Java
> routing decision is made here — nothing is decided in the client.

- Node (authority): `127.0.0.1:8000`, serves the original `/api/*` paths.
- Java (shadow): `${JAVA_HOST}:8081`, serves the rewritten `/v2/*` paths.
- This file is `include`d from the `http{}` context — do **not** wrap it in `http{}`.

---

## The routing rule

A request is proxied to **Java only when BOTH are true**:

1. its `/api` path is on the **generated allow-list** (`$vm_java_allowed`, built from
   the ticked rows of `PARITY_SIGNOFF.md`), **AND**
2. the **active selection mode** (`$vm_mode`) says Java for *this* request.

Anything else — unlisted path, the mode says no, or Java is unreachable on a GET —
is served by Node. Writes (POST/PUT/DELETE) are **never** retried on Node and are
**never** mirrored, so a request is never double-sent.

---

## The one switch: `$vm_mode`

Selection mode for **all** allow-listed routes is one line near the top of the conf:

```nginx
map $host $vm_mode { default "header"; }   # header | ip | percent | all | off
```

Edit the single word, then `sudo nginx -t && sudo nginx -s reload`. `$host` is just a
dummy constant key — ignore it. An unknown value **fails safe to Node**.

| Mode | A request goes to Java when… | Where you configure it | Default |
|------|------------------------------|------------------------|---------|
| `header`  | it carries `X-Use-Java: 1` | (per request / at the edge) | **active** |
| `ip`      | its source IP is listed | `geo $vm_sig_ip { … }` | list empty |
| `percent` | its stable per-user bucket is in the canary % | `split_clients $vm_sig_percent` | 0 % |
| `all`     | always (route is allow-listed) | — | — |
| `off`     | never (hard rollback) | — | — |

Default `header` + empty allow-list means **nothing goes to Java today**. No route's
enabled state changes until you tick rows in `PARITY_SIGNOFF.md` and regenerate.

### header mode (default)
Opt in per request with `X-Use-Java: 1`. Safest: instant rollback by simply not
sending the header. Useful for testers and for the mirror/compare workflow.

### ip mode
Add office/tester IPs to the `geo $vm_sig_ip` block (keyed on `$remote_addr`):
```nginx
geo $vm_sig_ip {
    default 0;
    203.0.113.10/32  1;
}
```
If the gateway sits behind an edge load balancer, enable nginx's `real_ip` module or
re-key this map on `$http_x_forwarded_for`, otherwise every client looks like the LB.

### percent mode (stable per-user canary)
`split_clients` murmur-hashes the user's auth header so the **same user always lands
on the same upstream**. Uncomment and raise the percentage:
```nginx
split_clients "$vm_auth_key" $vm_sig_percent {
    10.0%   1;      # 10% of users -> Java
    *        0;
}
```
`$vm_auth_key` prefers the `vm-user-auth` header and falls back to `Authorization`.
Anonymous requests (no auth header) hash to one constant bucket.

### all mode
Every request on an allow-listed route goes to Java. Use only once a route is fully
signed off.

### off mode
Hard rollback — nothing to Java, same effect as `gen_allowlist.py --disable-all`.

---

## Visibility

- **`X-Served-By: node|java`** is added to **every** response (`always`, so it shows on
  errors too). It is `node` by default, flips to `java` when the request is routed to
  Java, and returns to `node` if a GET falls back because Java was down.
- **Gateway access log** `/var/log/nginx/vm_gateway.log` (JSON): route, method, mode,
  `served_by`, upstream, status, `request_time`, `upstream_time`.
- **Mirror log** `/var/log/nginx/vm_mirror.log` (JSON): for shadow reads only — Java's
  status and time; the client never sees these.

```bash
tail -f /var/log/nginx/vm_gateway.log     # who served what, with timings
tail -f /var/log/nginx/vm_mirror.log      # Java shadow-read status + time
```

---

## Mirroring (reads only)

Optionally shadow **idempotent GET reads** to Java: Node still answers the client, a
copy is sent to Java in the background, and **Java's reply is discarded** (only its
status+time are logged). Enable a read by listing it in `$vm_mirror_allowed`:

```nginx
map $uri $vm_mirror_allowed {
    default 0;
    ~^/api/v1/user/available_balance$   1;   # GET read to shadow
}
```

Mirroring fires only when **method is GET, the path is mirror-listed, and the active
mode is not already routing the request to Java** (`$vm_do_mirror`). `mirror_request_body
off` guarantees no body is copied.

> **Never add POST / PUT / DELETE, auth, or money routes to the mirror.** The GET gate
> blocks non-GET even if one were listed by mistake, but do not rely on that — mirroring
> a write would double-execute it.

---

## Regenerating the allow-list

The block between the `BEGIN/END GENERATED ALLOW-LIST` markers is produced from the
**ticked** rows of `PARITY_SIGNOFF.md`. Do not hand-edit it.

```bash
python tools/gen_allowlist.py                 # preview to stdout (safe, no write)
python tools/gen_allowlist.py --in-place      # rewrite the marker block in the conf
# then re-render (envsubst) + nginx -t + reload  (see below)
```

Only `~^/api/health$` is enabled today (infra health check, not an app route).

---

## Rollback

Any one of these — all instant, zero app impact:

| # | Action | Scope |
|---|--------|-------|
| 1 | Set `map $host $vm_mode { default "off"; }` → `nginx -t && reload` | **all** routes → Node |
| 2 | `python tools/gen_allowlist.py --disable-all --in-place` | every route → Node |
| 3 | `python tools/gen_allowlist.py --disable /v1/foo --in-place` | **one** route → Node |
| 4 | In `header` mode: stop sending `X-Use-Java: 1` at the edge | header-opted traffic |

**Sticky single-route disable:** add the path to `tools/allowlist_disabled.txt` (one
`/api` path per line, `#` comments). `gen_allowlist.py` always drops those paths on
every regen even if they are ticked, so a route stays on Node until you remove it from
the file. Paths may be written `/v1/foo`, `v1/foo`, or `/api/v1/foo`.

A **Java outage needs no action for GET** — reads auto-fall back to Node. Writes fail
closed with `502` (never double-sent) until Java is back or the mode is `off`.

---

## Render, validate, reload

`${JAVA_HOST}` is a **deploy-time** variable; `$vm_mode` and all `$vm_*` are nginx
runtime variables and must **not** be substituted. Substitute only `JAVA_HOST`:

```bash
export JAVA_HOST=127.0.0.1        # the real Java host/IP for this environment
envsubst '${JAVA_HOST}' < gateway/nginx-allowlist.conf \
    | sudo tee /etc/nginx/conf.d/vedicmeet.conf >/dev/null
sudo nginx -t                     # validate (run this in the TEST env)
sudo nginx -s reload              # hot reload, no dropped connections
```

---

## Prove which upstream answered

`X-Served-By` is on every response, so each mode is testable with `curl`:

```bash
GW=http://GATEWAY            # the gateway hostname the apps use

# default header mode -------------------------------------------------------
curl -s -D - -o /dev/null $GW/api/health                      | grep -i x-served-by  # node
curl -s -D - -o /dev/null -H 'X-Use-Java: 1' $GW/api/health   | grep -i x-served-by  # java (if allow-listed)

# ip mode (after setting $vm_mode=ip and adding your IP to geo $vm_sig_ip) ---
curl -s -D - -o /dev/null $GW/api/health                      | grep -i x-served-by  # java from a listed IP

# percent mode (after $vm_mode=percent, canary % set) : STABLE per user ------
curl -s -D - -o /dev/null -H 'vm-user-auth: <jwt>' $GW/api/health | grep -i x-served-by  # same token -> same upstream

# all mode : every allow-listed request -> java
# off mode : always node
```

To confirm the mirror: with a read listed in `$vm_mirror_allowed` and `$vm_mode=header`
(no header sent), call the route — the client gets Node's answer (`X-Served-By: node`)
while a shadow line appears in `vm_mirror.log`.

---

## Rules

- **TEST environment only.** Never point this at or test against production.
- Do **not** change any route's enabled state as a side effect of other work — enabled
  state comes only from ticking `PARITY_SIGNOFF.md` + regenerating.
- Keep all defaults off: `$vm_mode=header`, `geo $vm_sig_ip` empty, percent `0%`,
  `$vm_mirror_allowed` empty.
- The apps point at the gateway hostname, never at Java.
