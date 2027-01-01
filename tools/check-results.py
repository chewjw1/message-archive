#!/usr/bin/env python3
"""Require complete local results for the release candidate and verify the output identities."""
import json
from pathlib import Path
from xml.etree import ElementTree as ET

build = Path(__file__).resolve().parents[1] / 'app/build'
suites = [ET.parse(path).getroot() for path in
          (build / 'test-results/testDebugUnitTest').glob('TEST-*.xml')]
counts = {k: sum(int(s.attrib.get(k, '0')) for s in suites)
          for k in ('tests', 'failures', 'errors', 'skipped')}
print('Unit tests', counts)
if counts['tests'] < 613 or any(counts[k] for k in ('failures', 'errors', 'skipped')):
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

manifest, = (build/'intermediates/merged_manifests/release').glob('*/AndroidManifest.xml')
merged = ET.parse(manifest).getroot()
a = '{http://schemas.android.com/apk/res/android}'
source = ET.parse(build.parent/'src/main/AndroidManifest.xml').getroot()
permissions = {node.get(a+'name') for node in source.findall('uses-permission')}
permissions.add('org.smsarchive.android.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION')
if {node.get(a+'name') for node in merged.findall('uses-permission')} != permissions:
    raise SystemExit('Check merged permissions')
exported = {(node.get(a+'name'), node.get(a+'permission')) for node in merged.find('application')
            if node.get(a+'exported') == 'true'}
if exported != {
    ('sms.backup.plus.service.ArchiveActivity', None),
    ('androidx.work.impl.background.systemjob.SystemJobService','android.permission.BIND_JOB_SERVICE'),
    ('androidx.work.impl.diagnostics.DiagnosticsReceiver','android.permission.DUMP'),
    ('androidx.profileinstaller.ProfileInstallReceiver','android.permission.DUMP')
}:
    raise SystemExit('Check exported component list')
print('Merged release permissions and exported components verified')
