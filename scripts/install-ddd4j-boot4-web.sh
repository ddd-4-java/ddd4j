#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
grep -q '<java.version>21</java.version>' "$root/pom.xml" || exit 1
exec bash "$root/scripts/install-ddd4j-boot-web.sh"
