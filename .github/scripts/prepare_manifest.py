#!/usr/bin/env python3
"""Keep the downloadable game update manifest in sync with game/index.html."""
from __future__ import annotations

import hashlib
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
GAME = ROOT / "game" / "index.html"
MANIFEST = ROOT / "game" / "version.json"

html_bytes = GAME.read_bytes()
html_text = html_bytes.decode("utf-8", errors="replace")
match = re.search(
    r'<meta\s+name=["\']qstrike-version["\']\s+content=["\']([^"\']+)',
    html_text,
    re.IGNORECASE,
)
version_name = match.group(1).strip() if match else "versão atual"
new_hash = hashlib.sha256(html_bytes).hexdigest()

if MANIFEST.exists():
    manifest = json.loads(MANIFEST.read_text(encoding="utf-8"))
else:
    manifest = {"version": version_name, "versionCode": 61}

old_hash = str(manifest.get("sha256", ""))
if old_hash.lower() != new_hash:
    manifest["versionCode"] = max(1, int(manifest.get("versionCode", 61))) + 1
    manifest["version"] = version_name
    manifest["sha256"] = new_hash
    manifest["gameFile"] = "index.html"
    manifest["notes"] = "Atualização publicada automaticamente pelo GitHub Actions."
    MANIFEST.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"Manifesto atualizado: versão {manifest['version']} (build {manifest['versionCode']}).")
else:
    print(f"Manifesto já está correto: versão {manifest.get('version')} (build {manifest.get('versionCode')}).")
