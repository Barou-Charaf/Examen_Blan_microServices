#!/usr/bin/env python3
"""Créer les secrets locaux sans écraser un fichier .env existant."""
from pathlib import Path
import os
import secrets

root = Path(__file__).resolve().parent.parent
lines = []
for line in (root / '.env.example').read_text().splitlines():
    if line and not line.startswith('#'):
        key, _, value = line.partition('=')
        line = f'{key}={secrets.token_hex(24)}' if key.endswith('_PASSWORD') else line
    lines.append(line)
try:
    fd = os.open(root / '.env', os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
except FileExistsError:
    print('.env existe déjà : conservé sans modification.')
else:
    with os.fdopen(fd, 'w') as output:
        output.write('\n'.join(lines) + '\n')
    print('.env créé avec des secrets locaux ; aucun secret affiché.')
