#!/usr/bin/env python3
"""Require complete local results for the beta and verify the output identities."""
import json
from pathlib import Path
from xml.etree import ElementTree as ET

build = Path(__file__).resolve().parents[1] / 'app/build'
suites = [ET.parse(path).getroot() for path in
          (build / 'test-results/testDebugUnitTest').glob('TEST-*.xml')]
counts = {k: sum(int(s.attrib.get(k, '0')) for s in suites)
          for k in ('tests', 'failures', 'errors', 'skipped')}
print('Unit tests', counts)
if counts['tests'] < 570 or any(counts[k] for k in ('failures', 'errors', 'skipped')):
    raise SystemExit('Missing or unsuccessful unit tests')
lint = ET.parse(build / 'reports/lint-results-release.xml').getroot()
if lint.findall('issue'):
    raise SystemExit('Review the release lint report')
print('No findings in the configured release lint checks')
for variant, suffix in [('debug', '.debug'), ('release', '')]:
    path = build / 'outputs/apk' / variant
    output = json.loads((path / 'output-metadata.json').read_text())
    apk, = output['elements']
    if output['applicationId'] != 'org.smsarchive.android' + suffix:
        raise SystemExit('Unexpected package ID')
    if not (path / apk['outputFile']).is_file():
        raise SystemExit('Missing build output')
    if variant == 'release' and not apk['outputFile'].endswith('-unsigned.apk'):
        raise SystemExit('This checkout should only produce unsigned release artifacts')
    print(variant, output['applicationId'], apk['versionName'], apk['outputFile'])
