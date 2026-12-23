#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REPORT_PATH="${DDD4J_CLOUD_MQ_RC_REPORT:-}"
POLICY="${DDD4J_CLOUD_MQ_RC_POLICY:-verified}"
OUTPUT_DIR="${DDD4J_REPORT_DIR:-${ROOT_DIR}/target/release-quality}/cloud-mq-rc"

if [[ "${OUTPUT_DIR}" != /* ]]; then
  OUTPUT_DIR="${ROOT_DIR}/${OUTPUT_DIR}"
fi
archived_report="${OUTPUT_DIR}/cloud-mq-rc-report.json"

if ! command -v jq >/dev/null 2>&1; then
  echo "[FAIL] jq is required to validate the cloud MQ report." >&2
  exit 1
fi

if ! command -v python3 >/dev/null 2>&1; then
  echo "[FAIL] python3 is required to validate the cloud MQ report." >&2
  exit 1
fi

case "${POLICY}" in
  verified|accepted-risk) ;;
  *)
    echo "[FAIL] unsupported cloud MQ release policy: ${POLICY}" >&2
    exit 1
    ;;
esac

cd "${ROOT_DIR}"
head_commit="$(git rev-parse HEAD)"
candidate_report="$(mktemp)"
trap 'rm -f -- "${candidate_report}"' EXIT

# An accepted-risk release keeps the missing cloud evidence explicit. It never
# invents broker executions and never rewrites BROKER-ADAPTERS to supported.
if [[ "${POLICY}" == "accepted-risk" && -z "${REPORT_PATH}" ]]; then
  owner="${DDD4J_CLOUD_MQ_RISK_OWNER:-}"
  reason="${DDD4J_CLOUD_MQ_RISK_REASON:-}"
  valid_until="${DDD4J_CLOUD_MQ_RISK_VALID_UNTIL:-}"
  if [[ -z "${owner}" || -z "${reason}" || -z "${valid_until}" ]]; then
    echo "[FAIL] accepted-risk requires a named owner, reason and expiry date." >&2
    exit 1
  fi
  if ! python3 - "${candidate_report}" "${owner}" "${reason}" "${valid_until}" "${head_commit}" <<'PYTHON'
import datetime
import json
import sys
from pathlib import Path

path, owner, reason, valid_until, commit = sys.argv[1:]
if not owner.strip() or len(owner) > 200 or any(marker in owner for marker in "\r\n"):
    raise ValueError("invalid risk owner")
if len(reason.strip()) < 20 or len(reason) > 2000 or any(marker in reason for marker in "\r\n"):
    raise ValueError("risk reason must explain the accepted limitation")
day = datetime.date.fromisoformat(valid_until)
if day < datetime.date.today():
    raise ValueError("risk acceptance has expired")
report = {
    "schemaVersion": "1.0",
    "reportKind": "ddd4j-cloud-mq-release-waiver",
    "decision": "accepted-risk",
    "cloudEvidence": "not-collected",
    "generatedAt": datetime.datetime.now(datetime.timezone.utc).isoformat().replace("+00:00", "Z"),
    "commit": commit,
    "riskOwner": owner,
    "reason": reason,
    "validUntil": valid_until,
    "scope": ["ons", "tdmq", "sqs"],
    "localEvidence": [
        "ONS SDK callback contract, retry and competing commit/release acceptance",
        "SQS compatible-endpoint publish, failure retry and competition acceptance",
        "TDMQ Pulsar protocol negative-ack retry and identity acceptance"
    ]
}
Path(path).write_text(json.dumps(report, sort_keys=True, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
PYTHON
  then
    echo "[FAIL] invalid cloud MQ release risk acceptance." >&2
    exit 1
  fi
  if ! jq -e --arg commit "${head_commit}" '
      .schemaVersion == "1.0"
      and .reportKind == "ddd4j-cloud-mq-release-waiver"
      and .decision == "accepted-risk"
      and .cloudEvidence == "not-collected"
      and .commit == $commit
      and (.riskOwner | type == "string" and length > 0)
      and (.reason | type == "string" and length >= 20)
      and (.validUntil | type == "string" and test("^\\d{4}-\\d{2}-\\d{2}$"))
      and (.scope | sort) == ["ons", "sqs", "tdmq"]
      and (.localEvidence | type == "array" and length == 3)
  ' "${candidate_report}" >/dev/null 2>&1; then
    echo "[FAIL] cloud MQ release risk acceptance is incomplete." >&2
    exit 1
  fi
  mkdir -p "${OUTPUT_DIR}"
  cp -- "${candidate_report}" "${archived_report}"
  echo "[ACCEPTED-RISK] ONS, TDMQ and AWS SQS remain cloud-unverified for ${head_commit}; release is authorized with the recorded limitation."
  exit 0
fi

# Preserve a single snapshot for both validation and the archive.
if ! python3 - "${REPORT_PATH}" "${candidate_report}" >/dev/null 2>&1 <<'PYTHON'
import hashlib
import json
from pathlib import Path
import sys
from urllib.parse import parse_qsl, urlsplit


def unique_object(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError("duplicate JSON member")
        result[key] = value
    return result


def reject_constant(_):
    raise ValueError("non-JSON number")


credential_parameters = {
    "accesskey", "access_key", "access_token", "client_secret", "password",
    "refresh_token", "secret", "secret_access_key", "secret_key", "session_token", "token",
}
if not sys.argv[1]:
    raise ValueError("missing report path")
artifact = Path(sys.argv[1])
source = artifact
if artifact.is_dir():
    reports = [path for path in artifact.rglob("*.json") if path.is_file()]
    if len(reports) != 1:
        raise ValueError("cloud MQ artifact must contain exactly one JSON report")
    source = reports[0]
raw_report = source.read_bytes()
report = json.loads(raw_report.decode("utf-8-sig"), object_pairs_hook=unique_object,
                    parse_constant=reject_constant)
if not isinstance(report, dict):
    raise ValueError("expected one JSON report object")
executions = report.get("executions", [])
for execution in executions:
    if not isinstance(execution.get("checks"), list) or not all(
            isinstance(field, str) and field.strip() for field in
            (execution.get("evidenceUri"), execution.get("region"), execution.get("clientVersion"))):
        raise ValueError("invalid broker evidence")
    uri = urlsplit(execution["evidenceUri"])
    if "@" in uri.netloc:
        raise ValueError("URI contains user information")
    for parameters in (uri.query, uri.fragment):
        if any(key.casefold().replace("-", "_") in credential_parameters
               for key, _ in parse_qsl(parameters, keep_blank_values=True)):
            raise ValueError("URI contains a credential parameter")

if artifact.is_dir():
    broker_logs = {broker: list(artifact.rglob(f"{broker}.raw.log")) for broker in ("ons", "tdmq", "sqs")}
    if any(broker_logs.values()):
        for broker, logs in broker_logs.items():
            matches = [execution for execution in executions if execution["broker"] == broker]
            if len(logs) != 1 or len(matches) != 1:
                raise ValueError("expected one log and one record for each broker")
            digest = hashlib.sha256(logs[0].read_bytes()).hexdigest()
            if digest != matches[0]["rawLogSha256"]:
                raise ValueError("broker log checksum differs from report")
Path(sys.argv[2]).write_bytes(raw_report)
PYTHON
then
  rm -f -- "${archived_report}"
  echo "[FAIL] Cloud MQ evidence requires one readable JSON report, matching attached logs and no credential fields." >&2
  exit 1
fi
rm -f -- "${archived_report}"

required_checks='["ack", "competition", "consume", "failure", "message-id", "publish", "retry"]'

if [[ "${POLICY}" == "accepted-risk" ]]; then
  if ! python3 - "${candidate_report}" >/dev/null 2>&1 <<'PYTHON'
import datetime
import json
import sys
from pathlib import Path

report = json.loads(Path(sys.argv[1]).read_text())
day = datetime.date.fromisoformat(report["validUntil"])
if day < datetime.date.today():
    raise ValueError("waiver expired")
PYTHON
  then
    echo "[FAIL] the archived cloud MQ release waiver has expired." >&2
    exit 1
  fi
  if ! jq -e --arg commit "${head_commit}" '
      .schemaVersion == "1.0"
      and .reportKind == "ddd4j-cloud-mq-release-waiver"
      and .decision == "accepted-risk"
      and .cloudEvidence == "not-collected"
      and .commit == $commit
      and (.riskOwner | type == "string" and length > 0)
      and (.reason | type == "string" and length >= 20)
      and (.validUntil | type == "string" and test("^\\d{4}-\\d{2}-\\d{2}$"))
      and (.scope | sort) == ["ons", "sqs", "tdmq"]
      and (.localEvidence | type == "array" and length == 3)
  ' "${candidate_report}" >/dev/null 2>&1; then
    echo "[FAIL] the archived cloud MQ decision is not a matching accepted-risk release waiver." >&2
    exit 1
  fi
  mkdir -p "${OUTPUT_DIR}"
  cp -- "${candidate_report}" "${archived_report}"
  echo "[ACCEPTED-RISK] Reused the ONS, TDMQ and AWS SQS release waiver for ${head_commit}; cloud evidence remains absent."
  exit 0
fi

if ! jq -e --arg commit "${head_commit}" --argjson required "${required_checks}" '
    def hostname:
        type == "string"
        and (sub("\\.\\z"; "") |
            length <= 253
            and (split(".") | all(.[]; test("\\A[A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?\\z"))));

    .schemaVersion == "1.0"
    and .reportKind == "ddd4j-cloud-mq-rc"
    and .commit == $commit
    and (.generatedAt | type == "string" and length > 0)
    and ([.executions[].broker] | sort) == ["ons", "sqs", "tdmq"]
    and all(.executions[];
        (.result == "passed")
        and (.region | type == "string" and length > 0)
        and (.endpointHost | hostname)
        and (.clientVersion | type == "string" and length > 0)
        and (.rawLogSha256 | test("^[0-9a-f]{64}$"))
        and (.evidenceUri | type == "string" and length > 0)
        and ((.checks | sort) == ($required | sort))
    )
    and ([.. | objects | keys[]? | ascii_downcase | select(test("secret|password|access[-_]?key|token"))] | length == 0)
' "${candidate_report}" >/dev/null 2>&1; then
  echo "[FAIL] Cloud MQ evidence is incomplete, contains a failed broker run, or may expose credentials." >&2
  exit 1
fi

mkdir -p "${OUTPUT_DIR}"
if ! cp -- "${candidate_report}" "${archived_report}"; then
  rm -f -- "${archived_report}"
  exit 1
fi
echo "[PASS] ONS, TDMQ and AWS SQS cloud release-candidate evidence matches ${head_commit}."
