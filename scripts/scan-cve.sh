#!/usr/bin/env bash
set -euo pipefail
ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CVE_DIR="${DDD4J_REPORT_DIR:-${ROOT_DIR}/target/release-quality}/cve"
cd "${ROOT_DIR}"
if [[ "${DDD4J_ENABLE_CVE_SCAN:-false}" != "true" ]]; then
  echo "[SKIP] CVE scan is disabled"
  exit 0
fi
if [[ -z "${NVD_API_KEY:-}" ]]; then
  echo "[FAIL] NVD_API_KEY is required" >&2
  exit 1
fi
rm -rf "${CVE_DIR}" && mkdir -p "${CVE_DIR}"
./mvnw -B -ntp -DskipTests org.owasp:dependency-check-maven:12.2.2:aggregate \
  -Dformat=ALL -Dodc.outputDirectory="${CVE_DIR}" \
  -DfailBuildOnCVSS=7 -DfailOnError=true -DnvdApiKeyEnvironmentVariable=NVD_API_KEY
python3 -B - "$CVE_DIR/dependency-check-report.json" <<'PYTHON'
from pathlib import Path
import sys

from scripts.dependencies.check_dependencies import validate_scan_report

validate_scan_report(Path(sys.argv[1]))
PYTHON
echo "[PASS] CVE reports generated in ${CVE_DIR}; CVSS 7.0 or higher blocks the build."
