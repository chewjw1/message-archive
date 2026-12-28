#!/usr/bin/env python3
"""Check an allowlisted source ZIP before distribution, or the staged Git snapshot with --staged.
This is a first pass only. Review screenshots, fixtures, commits and binary files separately."""
import re, sys, stat, subprocess, zipfile
from pathlib import PurePosixPath as Path
EXCLUDE=re.compile(r'(^|/)(build|signing|\.git|\.gradle|recovery|\.idea|\.env[^/]*)/|(?:local|keystore|signing)\.properties$|google-services\.json$|client_secret|recovery.*\.txt$|\.(?:apk|idsig|aab|jks|p12|pfx|key|keystore|pem|sqlite.*|db(-.*)?|log|tmp|mbox|eml|csv|zip)$',re.I)
SECRETS=re.compile(rb'-----BEGIN [A-Z ]{0,12}PRIVATE KEY-----|(?:gh[pousr]_|github_pat_)[A-Za-z0-9_]{30,}|AKIA[0-9A-Z]{16}|AIza[0-9A-Za-z_-]{35}|^ *(?:storePassword|keyPassword|app_password|access_token|refresh_token) *= *[^\s]{8,}',re.M)
def validate(path,read):
    p=Path(path)
    if p.is_absolute() or '..' in p.parts or '\\' in path or EXCLUDE.search(path):
        raise ValueError('Unexpected private or generated file')
    raw=read()
    if raw.startswith((b'SQLite format 3',b'\xfe\xed\xfe\xed')) or SECRETS.search(raw):
        raise ValueError('Possible sensitive data. File content withheld.')
def verify(name):
    count=0
    if name=='--staged':
        output=subprocess.check_output(['git','ls-files','--stage','-z'])
        for row in output.split(b'\x00'):
            if not row:continue
            head,path=row.split(b'\t',1)
            mode,blob,stage=head.split()
            if stage!=b'0' or mode not in (b'100644',b'100755'):raise ValueError('Review link or conflict')
            validate(path.decode(),lambda:subprocess.check_output(['git','cat-file','blob',blob]))
            count+=1
    else:
        with zipfile.ZipFile(name) as z:
            if len(set(z.namelist()))!=len(z.namelist()):raise ValueError('Repeated paths')
            for item in z.infolist():
                if item.is_dir():continue
                if stat.S_ISLNK(item.external_attr>>16):raise ValueError('Review link')
                validate(item.filename,lambda:z.read(item))
                count+=1
    if not count:raise ValueError('Empty snapshot')
    print('PASS',count,'files checked for unsafe paths, key files, databases and common secret patterns')
if __name__=='__main__':
    if len(sys.argv)!=2:raise SystemExit('Usage: check-release.py SOURCE.zip or check-release.py --staged')
    verify(sys.argv[1])
