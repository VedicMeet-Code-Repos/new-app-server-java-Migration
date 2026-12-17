"""Read-only inventory of a pinned Node Git ref against the Java working tree.

Never imports or executes the Node application, reads .env, or accesses a database.
The static inventory is evidence for review, not a functional-parity certification.
"""
from __future__ import annotations

import argparse
import csv
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import re
import subprocess


def run(*args: str) -> str:
    return subprocess.check_output(args, encoding="utf-8", errors="replace")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--node", required=True, type=Path)
    parser.add_argument("--java", required=True, type=Path)
    parser.add_argument("--scanner", required=True, type=Path)
    parser.add_argument("--ref", default="origin/production")
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--legacy-only", action="store_true", help="Inventory the immutable legacy ref without opening Java files")
    args = parser.parse_args()
    node = args.node.resolve()
    java = args.java.resolve()
    commit = run("git", "-C", str(node), "rev-parse", args.ref).strip()
    paths = set(run("git", "-C", str(node), "ls-tree", "-r", "--name-only", commit).splitlines())

    spec = importlib.util.spec_from_file_location("parity_scanner", args.scanner)
    scanner = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(scanner)
    original_read = scanner.read
    blobs: dict[str, str] = {}

    def source(relative: str) -> str:
        if relative not in blobs:
            blobs[relative] = run("git", "-C", str(node), "show", f"{commit}:{relative}")
        return blobs[relative]

    def read(file: str) -> str:
        path = Path(file).resolve()
        if path.is_relative_to(node):
            return source(path.relative_to(node).as_posix())
        return original_read(file)

    def resolve(current: str, relative: str) -> str | None:
        base = os.path.normpath(os.path.join(os.path.dirname(current), relative))
        for candidate in (base + ".js", os.path.join(base, "index.js"), base):
            path = Path(candidate).resolve()
            if path.is_relative_to(node) and path.relative_to(node).as_posix() in paths:
                return str(path)
        return None

    scanner.read = read
    scanner.resolve = resolve
    routes = scanner.node_routes(str(node))
    print(f"Discovered {len(routes)} Node routes at {commit}", flush=True)
    java_routes = {} if args.legacy_only else scanner.java_routes(str(java))
    args.out.mkdir(parents=True, exist_ok=True)
    rows = []
    consultation = []
    for (method, path), route in sorted(routes.items(), key=lambda entry: (entry[0][1], entry[0][0])):
        java_path, _, target = scanner.find_java(java_routes, method, path)
        body = route["text"]
        relative = route["file"].replace("\\", "/")
        raw = source(relative)
        suffix = path.split("/")[-1]
        anchor = re.search(r"router\." + method.lower() + r"\(\s*['\"](?:[^'\"]*/)?" + re.escape(suffix) + r"['\"]", raw)
        line = raw[:anchor.start()].count("\n") + 1 if anchor else None
        fields = sorted(set(re.findall(r"(?:req|_request)\.(?:body|query|params)\??\.([A-Za-z_]\w*)", body)))
        fields += sorted(set(re.findall(r"_request\??\.([A-Za-z_]\w*)", body)) - set(fields))
        row = {
            "method": method, "node_path": "/api" + path,
            "node_source": relative, "line_hint": line,
            "node_auth": sorted(route["roles"]), "validators": route["schemas"],
            "observed_input_fields": fields,
            "explicit_http_statuses": route["statuses"],
            "model_operations": sorted(set(re.findall(r"models\.(\w+)\.(\w+)\s*\(", body))),
            "java_path": java_path,
            "java_handler": target["handler"] if target else None,
            "evidence": "STATIC_ONLY_NOT_CONTRACT_VERIFIED",
        }
        rows.append(row)
        if "/session/" in path or "/waitlist" in path or path.startswith("/call/") or path.startswith("/webhook/exotel"):
            consultation.append(row)

    background = []
    manifest = []
    for path in sorted(paths):
        # Configuration/key material is deliberately outside the source-text scan.
        if not path.endswith(".js") or not (path.startswith(("rest-apis/", "utils/classes/", "utils/models/", "utils/validators/", "utils/functions/", "utils/queues/", "sockets/"))
                or path in ("worker.js", "queue-worker.js", "index.js")):
            continue
        if any(part in path.lower() for part in ("credential", "firebase-admin", "service-account", "serviceaccount")):
            continue
        text = source(path)
        manifest.append({"path": path, "sha256": hashlib.sha256(text.encode()).hexdigest(), "lines": len(text.splitlines())})
        if len(manifest) % 50 == 0:
            print(f"Read {len(manifest)} immutable source files", flush=True)
        declarations = scanner.strip_comments(text)
        jobs = re.findall(r"name\s*:\s*['\"]([\w:-]+)['\"]\s*,\s*cron\s*:\s*['\"]([^'\"]+)['\"]", declarations)
        queues = re.findall(r"new\s+(?:Queue|Worker)\(\s*['\"]([\w:-]+)['\"]", declarations)
        queues += re.findall(r"QUEUE_NAME\s*=\s*['\"]([\w:-]+)['\"]", declarations)
        events = re.findall(r"(?:socket|client)\.on\(\s*['\"]([\w:-]+)['\"]", declarations)
        if jobs or queues or events:
            background.append({"source": path, "crons": jobs, "queues": sorted(set(queues)), "socket_events": sorted(set(events))})
    report = {"source_commit": commit, "source_ref": args.ref, "java_inventory_performed": not args.legacy_only, "legacy_files_scanned": len(manifest),
              "node_route_count": len(rows), "java_mapping_count": len(java_routes),
              "consultation_route_count": len(consultation), "routes": rows,
              "consultation_routes": consultation, "background": background,
              "limitations": ["Static scanner is heuristic, not runtime Express registration.",
                              "Presence of a route is not behavioral or provider parity.",
                              "Input field extraction is not a complete Joi schema.",
                              "No live database, provider or production requests were made."]}
    (args.out / "inventory.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
    (args.out / "source-manifest.json").write_text(json.dumps(manifest, indent=2), encoding="utf-8")
    columns = ("method", "node_path", "node_source", "line_hint", "node_auth", "validators", "java_path", "java_handler", "evidence")
    with (args.out / "route-inventory.csv").open("w", newline="", encoding="utf-8") as output:
        writer = csv.DictWriter(output, fieldnames=columns, extrasaction="ignore")
        writer.writeheader()
        writer.writerows(rows)
    print(json.dumps({key: report[key] for key in ("source_commit", "legacy_files_scanned", "node_route_count", "java_mapping_count", "consultation_route_count")}, indent=2))


if __name__ == "__main__":
    main()
