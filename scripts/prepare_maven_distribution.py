"""Populate the target checkout's pinned Maven Wrapper cache without running a build."""

import hashlib
import os
from pathlib import Path
import subprocess
import sys
import tempfile

# Apache Maven binary ZIPs, cross-checked against the published release SHA-512.
pins = {
    "3.9.16": "5af3b743dd8b876b5c45da33b676251e5f1687712644abb4ee519ca56e1d89ce",
    "4.0.0-rc-6": "e7a17cac56ac3693ca5c8a67b4101b74fcb52df6ccd93319d5acb27bf3c27cb6",
}


def prepare(project):
    props = dict(line.split("=", 1) for line in (project / ".mvn/wrapper/maven-wrapper.properties")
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
    home = project / (os.environ.get("MAVEN_USER_HOME") or Path.home() / ".m2")
    cache = home / "wrapper" / "dists" / name / f"{key:x}"
    if os.access(cache / "bin/mvn", os.X_OK):
        return
    if cache.exists():
        raise SystemExit("Incomplete Maven Wrapper cache. Refusing to overwrite it.")

    # An explicitly configured private mirror must keep its own authentication and URL.
    if base not in (central, "https://repo1.maven.org/maven2", "https://maven-central.storage-download.googleapis.com/maven2"):
        probe = subprocess.run(["sh", "./mvnw", "--version"], cwd=project,
                               env=dict(os.environ, distributionSha256Sum=pins[version]),
                               stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        if probe.returncode:
            raise SystemExit("Configured Maven Wrapper mirror failed.")
        return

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


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("Usage: prepare_maven_distribution.py <project-root>")
    prepare(Path(sys.argv[1]).resolve(strict=True))
