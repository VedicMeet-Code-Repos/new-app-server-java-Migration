"""Summarize actual reports without equating a green local suite to migration sign-off."""
import argparse
import json
import re
from pathlib import Path
import xml.etree.ElementTree as ET


def totals(directory):
    result = {key: 0 for key in ("tests", "failures", "errors", "skipped")}
    result["suites"] = 0
    for path in directory.glob("TEST-*.xml"):
        root = ET.parse(path).getroot()
        result["suites"] += 1
        for key in ("tests", "failures", "errors", "skipped"):
            result[key] += int(root.get(key, 0))
    result["status"] = "NOT_RUN" if result["suites"] == 0 else "FAILED" if result["errors"] or result["failures"] else "PASSED"
    return result


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--java", type=Path, default=Path(__file__).resolve().parent.parent)
    parser.add_argument("--inventory", type=Path)
    parser.add_argument("--datastore-log", type=Path)
    parser.add_argument("--build-dir", type=Path, help="Actual isolated Maven output directory; defaults to JAVA/target")
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    build = args.build_dir if args.build_dir else args.java / "target"
    result = {"overall_functional_parity": "NOT_CERTIFIED", "build_directory": str(build.resolve()),
              "default_suite": totals(build / "surefire-reports"),
              "datastore_suite": totals(build / "datastore-reports"),
              "node_vs_java_http_socket_e2e": "NOT_RUN",
              "provider_sandbox_delivery": "NOT_RUN",
              "production_like_load_soak": "NOT_RUN"}
    if args.datastore_log:
        log = args.datastore_log.read_text(encoding="utf-8", errors="replace")
        if "Could not find a valid Docker environment" in log:
            result["datastore_suite"]["status"] = "BLOCKED_DOCKER"
            result["datastore_suite"]["evidence_log"] = str(args.datastore_log)
            result["datastore_suite"]["setup_failed_before_test_methods"] = True
            test_source = args.java / "src/datastore-test/java/com/vedicmeet/appserver/consultation/ConsultationDatastoreTest.java"
            result["datastore_suite"]["methods_not_executed"] = len(re.findall(r"@Test\b", test_source.read_text(encoding="utf-8")))
            result["datastore_suite"]["note"] = "Docker setup failed before the test methods. This is not successful integration coverage."
    if args.inventory:
        inventory = json.loads(args.inventory.read_text(encoding="utf-8"))
        result["source_commit"] = inventory["source_commit"]
        result["static_discovery"] = {"node_routes": inventory["node_route_count"],
            "java_mappings": inventory["java_mapping_count"],
            "consultation_routes": inventory["consultation_route_count"],
            "consultation_mapped": sum(route["java_path"] is not None for route in inventory["consultation_routes"]),
            "note": "Static presence is not verified functional behavior."}
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(result, indent=2))


if __name__ == "__main__":
    main()
