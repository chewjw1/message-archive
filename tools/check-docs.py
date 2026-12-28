#!/usr/bin/env python3
"""Validate repository-local Markdown links and screenshot references."""
import re
from pathlib import Path

root = Path(__file__).resolve().parents[1]
pages = sorted([*root.glob('*.md'), *(root / 'docs').rglob('*.md')])
expected = {'README.md', 'CHANGELOG.md', 'SECURITY.md', 'PRIVACY.md', 'CONTRIBUTING.md',
            'docs/SETUP.md', 'docs/TESTING.md', 'docs/ARCHITECTURE.md'}
missing = expected - {p.relative_to(root).as_posix() for p in pages}
if missing:
    raise SystemExit(f'Missing pages {sorted(missing)}')
references = 0
for page in pages:
    body = page.read_text(encoding='utf-8')
    for name in re.findall(r'(?:\]\(|\bsrc=")([^)"\s]+)', body):
        if name.startswith(('https://', '#')):
            continue
        target = (page.parent / name.split('#', 1)[0]).resolve()
        if root not in target.parents or not target.exists():
            raise SystemExit(f'Broken link in {page.name} to {name}')
        references += 1
print(f'PASS {len(pages)} pages and {references} local documentation links')
