"""只接收本仓库、同一候选提交、成功的手动验收运行。"""
import json
import os
import re
import subprocess
import sys


def validate(run, repository, commit, producer):
    if producer not in ('cloud-broker', 'release-candidate', 'source'):
        raise ValueError('unknown evidence producer')
    if (run.get('head_sha') != commit or run.get('repository', {}).get('full_name') != repository
            or run.get('head_repository', {}).get('full_name') != repository
            or run.get('status') != 'completed' or run.get('conclusion') != 'success'
            or run.get('event') != 'workflow_dispatch'
            or (producer != 'source' and run.get('path') != f'.github/workflows/{producer}.yml')):
        raise ValueError('missing successful evidence for this repository, workflow and commit')


if __name__ == '__main__':
    run_id = os.environ.get('EVIDENCE_RUN_ID', '')
    if not re.fullmatch('[1-9][0-9]*', run_id):
        raise SystemExit('a successful evidence run ID is required')
    repo = os.environ['GITHUB_REPOSITORY']
    sha = subprocess.check_output(['git', 'rev-parse', 'HEAD'], text=True).strip()
    data = subprocess.check_output(['gh', 'api', f'repos/{repo}/actions/runs/{run_id}'])
    validate(json.loads(data), repo, sha, sys.argv[1])
