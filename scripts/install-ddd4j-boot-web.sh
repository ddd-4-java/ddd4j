#!/usr/bin/env bash
# Install the pinned Spring Boot Web and authentication adapters without relying on a mutable snapshot.
set -euo pipefail

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
jdk=$(
  python3 - "$root/pom.xml" <<'PYTHON'
import sys
import xml.etree.ElementTree as ET
print(ET.parse(sys.argv[1]).findtext("{*}properties/{*}java.version"))
PYTHON
)
case "$jdk" in
1.8) revision=22c433aa155b276b0bf3ede2515edf8c6b3c902e ;;
17) revision=5201dea59e8d0c8691ed22608c543297426db704 ;;
21) revision=f5ae36355e83259eded49ba018a8e3c8d9ecacab ;;
*)
  echo "Unsupported JDK $jdk" >&2
  exit 1
  ;;
esac
source_dir=$(mktemp -d "${TMPDIR:-/tmp}/ddd4j-boot-web.XXXXXXXX")
trap 'rm -rf -- "$source_dir"' EXIT

modules=:ddd4j-bom,:ddd4j-runtime-spring,:ddd4j-web-webmvc,:ddd4j-web-webflux
if [[ "$jdk" != 17 ]]; then
  modules+=,:ddd4j-auth-spring,:ddd4j-auth-satoken,:ddd4j-auth-shiro
fi
if [[ "$jdk" == 1.8 ]]; then
  modules=:ddd4j-parent,$modules
fi
(cd "$root" && bash mvnw -B --no-transfer-progress -pl "$modules" -am -DskipTests install)

git -C "$source_dir" init --quiet
git -C "$source_dir" fetch --quiet --depth 1 https://github.com/ddd-4-java/ddd4j-boot.git "$revision"
git -C "$source_dir" checkout --quiet --detach FETCH_HEAD
test "$(git -C "$source_dir" rev-parse HEAD)" = "$revision"

args=()
wrapper="$root/mvnw"
modules=(. ddd4j-boot-dependencies ddd4j-boot-core ddd4j-boot-web
  ddd4j-boot-web/ddd4j-boot-web-webmvc ddd4j-boot-web/ddd4j-boot-web-webflux ddd4j-boot-auth)
if [[ "$jdk" != 17 ]]; then
  modules+=(ddd4j-boot-auth/ddd4j-boot-auth-satoken ddd4j-boot-auth/ddd4j-boot-auth-shiro)
fi
if [[ "$jdk" == 1.8 ]]; then
  # Supply missing Javadoc tags in the pinned sources so doclint stays enabled.
  git -C "$source_dir" apply "$root/scripts/patches/boot-2.7-javadoc.diff"

  # Use the consuming JDK 8 line's Jackson family when building the adapters.
  jackson_version=$(
    python3 - "$root/ddd4j-dependencies/pom.xml" <<'PYTHON'
import sys
import xml.etree.ElementTree as ET
print(ET.parse(sys.argv[1]).find("{*}properties/{*}jackson.version").text)
PYTHON
  )

  args+=("-Djackson.version=$jackson_version" "-Djackson-bom.version=$jackson_version")
elif [[ "$jdk" == 21 ]]; then
  wrapper="$source_dir/mvnw"
fi
cd "$source_dir"
for module in "${modules[@]}"; do
  bash "$wrapper" -B --no-transfer-progress -N -f "$module/pom.xml" "${args[@]}" -DskipTests install
done
