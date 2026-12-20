#!/usr/bin/env bash
set -euo pipefail

line="${1:?Usage: install-mybatis-plus-enhance.sh <line> <project-root>}"
project_root="$(cd "${2:?Project root is required}" && pwd -P)"
case "$line" in
1.0.x)
  annotation_sha=d7aeffe0ca92692113a587756e79937ed29157b8
  enhance_sha=a50f560790f4f266885233a2f4b3711e83ba9e7a
  validation_sha=b6576da2fad6b3c091b1711dd9deb61096f9a4d1
  ;;
2.0.x)
  annotation_sha=0fdb0d32f8fdc1840e232414f92166b53bab1d6d
  enhance_sha=7a097c048ec67a7e614ba0fb67bf4b0db5072cec
  validation_sha=f800df7327d27bdc39a83893ba841e24b216236a
  ;;
3.0.x)
  annotation_sha=c90c25cd3e8c1f37d455058e50e8a6572b7981ff
  enhance_sha=ee910e6dcbb32b36187712327215074431558f5c
  validation_sha=f6d38c514d2eed54aa3929d4e210686a1cbe6cf5
  ;;
*)
  echo "Unsupported MyBatis-Plus Enhance line: $line" >&2
  exit 1
  ;;
esac

source_dir="$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/ddd4j-mybatis-enhance.XXXXXX")"
trap 'rm -rf "$source_dir"' EXIT

checkout_dependency() {
  local repository="$1" revision="$2" destination="$3"
  git init --quiet "$destination"
  git -C "$destination" fetch --quiet --depth 1 "https://github.com/easy-4-java/$repository.git" "$revision"
  git -C "$destination" checkout --quiet --detach FETCH_HEAD
  test "$(git -C "$destination" rev-parse HEAD)" = "$revision"
  echo "Building $repository at $revision for $line"
}

checkout_dependency mybatis-enhance "$annotation_sha" "$source_dir/annotation"
checkout_dependency mybatis-plus-enhance "$enhance_sha" "$source_dir/plus"
checkout_dependency validation-api-extension "$validation_sha" "$source_dir/validation"
if [[ "$line" == 2.0.x ]]; then
  # This revision uses Reactor's contextWrite, required by the Spring 6 runtime.
  checkout_dependency spring-extension 8386dec0e00ed6b23a853188db2028c3eb92bedc "$source_dir/spring-extension"
fi

cd "$project_root"
maven=(sh ./mvnw -B --no-transfer-progress -DskipTests -Djacoco.skip=true -Dgpg.skip=true)

# Prime only the distribution. Never retry a Maven invocation based on its output.
# The checkout may differ from the workflow's branch in cross-line jobs.
python3 - <<'PY'
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile

# Apache Maven binary ZIPs, cross-checked against the published release SHA-512.
pins = {
    "3.9.16": "5af3b743dd8b876b5c45da33b676251e5f1687712644abb4ee519ca56e1d89ce",
    "4.0.0-rc-6": "e7a17cac56ac3693ca5c8a67b4101b74fcb52df6ccd93319d5acb27bf3c27cb6",
}
props = dict(line.split("=", 1) for line in Path(".mvn/wrapper/maven-wrapper.properties")
             .read_text().splitlines() if "=" in line and not line.startswith("#"))
url = props["distributionUrl"]
version = url.split("/")[-2]
name = f"apache-maven-{version}"
suffix = f"/org/apache/maven/apache-maven/{version}/{name}-bin.zip"
central = "https://repo.maven.apache.org/maven2"
if version not in pins or url != central + suffix:
    raise SystemExit("Unknown Maven Wrapper distribution. Verify its release and update the pins.")
if props.get("distributionSha256Sum", pins[version]) != pins[version]:
    raise SystemExit("Maven Wrapper checksum conflicts with the release pin.")

# Maven Wrapper 3.3.4 only-script uses Java String.hashCode as the cache key.
base = os.environ.get("MVNW_REPOURL") or central
key = 0
for char in base + suffix:
    key = (31 * key + ord(char)) & 0xffffffff
home = Path(os.environ.get("MAVEN_USER_HOME") or Path.home() / ".m2")
cache = home / "wrapper" / "dists" / name / f"{key:x}"
if os.access(cache / "bin/mvn", os.X_OK):
    raise SystemExit(0)
if cache.exists():
    raise SystemExit("Incomplete Maven Wrapper cache. Refusing to overwrite it.")

# An explicitly configured private mirror must keep its own authentication and URL.
if base not in (central, "https://repo1.maven.org/maven2", "https://maven-central.storage-download.googleapis.com/maven2"):
    probe = subprocess.run(["sh", "./mvnw", "--version"], env=dict(os.environ, distributionSha256Sum=pins[version]),
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    if probe.returncode:
        raise SystemExit("Configured Maven Wrapper mirror failed.")
    raise SystemExit(0)

archive = f"https://archive.apache.org/dist/maven/maven-{version[0]}/{version}/binaries/{name}-bin.zip"
cache.parent.mkdir(parents=True, exist_ok=True)
with tempfile.TemporaryDirectory(dir=cache.parent) as tmp:
    package = Path(tmp) / "distribution.zip"
    for endpoint in (base + suffix, archive):
        result = subprocess.run(["curl", "-q", "--fail", "--silent", "--location", "--proto", "=https",
                                 "--connect-timeout", "15", "--max-time", "120", "-o", str(package), endpoint],
                                stderr=subprocess.DEVNULL)
        if result.returncode == 0:
            break
        print(f"Unable to download {name} from {endpoint.split('/')[2]}")
    else:
        raise SystemExit("Maven distribution unavailable from both official sources.")
    if hashlib.sha256(package.read_bytes()).hexdigest() != pins[version]:
        raise SystemExit("Maven distribution SHA-256 mismatch.")
    subprocess.run(["unzip", "-q", str(package), "-d", tmp], check=True)
    extracted = Path(tmp) / name
    if not os.access(extracted / "bin/mvn", os.X_OK):
        raise SystemExit("Missing Maven executable in verified ZIP.")
    (extracted / "mvnw.url").write_text(base + suffix + "\n")
    try:
        extracted.rename(cache)
    except OSError:
        if not os.access(cache / "bin/mvn", os.X_OK):
            raise
PY

"${maven[@]}" -f "$source_dir/annotation/pom.xml" -pl mybatis-enhance-annotation -am install
"${maven[@]}" -f "$source_dir/plus/pom.xml" -pl mybatis-plus-enhance-extension -am install
"${maven[@]}" -f "$source_dir/validation/pom.xml" install
echo "Installed MyBatis-Plus Enhance and Validation API Extension for $line"
if [[ "$line" == 2.0.x ]]; then
  "${maven[@]}" -f "$source_dir/spring-extension/pom.xml" install
fi
