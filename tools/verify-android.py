#!/usr/bin/env python3
"""Local defensive checks on the archive app's declared Android boundaries."""
from pathlib import Path
from xml.etree import ElementTree as ET
import re
root=Path(__file__).resolve().parents[1]
main=root/'app/src/main'
android='{http://schemas.android.com/apk/res/android}'
manifest=ET.parse(main/'AndroidManifest.xml')
app=manifest.find('application')
def need(condition,reason):
    if not condition: raise SystemExit('FAIL '+reason)
for name in ('allowBackup','usesCleartextTraffic','fullBackupContent'):
    need(app.get(android+name)=='false',name)
need(app.get(android+'dataExtractionRules')=='@xml/private_data_rules','data extraction rules')
for relative,modes in [('xml',['cloud-backup','device-transfer']),('xml-v36',['cloud-backup','device-transfer','cross-platform-transfer'])]:
    rules=ET.parse(main/'res'/relative/'private_data_rules.xml')
    for mode in modes:
        domains={entry.get('domain') for entry in rules.findall(mode+'/exclude') if entry.get('path')=='.'}
        need(domains==set('file database sharedpref root device_root device_file device_database device_sharedpref external'.split()),relative+'/'+mode)
names={tag.get(android+'name') for tag in manifest.findall('uses-permission')}
need(names=={'android.permission.'+tag for tag in 'READ_SMS READ_CALL_LOG READ_CONTACTS INTERNET RUN_USER_INITIATED_JOBS ACCESS_NETWORK_STATE WAKE_LOCK RECEIVE_BOOT_COMPLETED FOREGROUND_SERVICE FOREGROUND_SERVICE_DATA_SYNC POST_NOTIFICATIONS'.split()},'review permission changes')
exported=set()
for component in app:
    if component.tag in ('service','provider','receiver','activity','activity-alias'):
        need(component.get(android+'exported') in ('true','false'),'implicit component exposure')
        if component.get(android+'exported')=='true':exported.add(component.get(android+'name'))
need(exported=={'sms.backup.plus.service.ArchiveActivity'},'exported components')
source=main/'java/sms/backup/plus/service'
need('mail.imaps.ssl.checkserveridentity","true"' in (source/'Mailbox.java').read_text(),'IMAP server identity')
need('setSaveEnabled(false)' in (source/'LocalScreen.java').read_text(),'field state')
need('PeriodicWorkRequest.Builder' in (source/'AutoSchedule.java').read_text(),'periodic scheduler')
for item in ('GroupWorker','GroupSweep','BrowseSearch','RecoveryCheck','HistoryMail'):
    need(not re.search(r'\.appenduid\(|\.expunge\(|\.sendMessage\(|\.deleteMessages\(', (source/(item+'.java')).read_text()),item+' requires review')
print('PASS source permission set, component exposure, extraction exclusions, IMAP configuration and selected read-only paths')
