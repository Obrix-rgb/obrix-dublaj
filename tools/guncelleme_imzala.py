#!/usr/bin/env python3
"""update.json imzalar. İmza metni Guncelleme.java#imzaMetni ile birebir aynıdır.

Kullanım:
  python3 tools/guncelleme_imzala.py taslak.json keys/guncelleme-ozel.pem update.json
"""
import base64
import hashlib
import json
import subprocess
import sys
from pathlib import Path


def imza_metni(m: dict) -> str:
    notlar = str(m.get("notlar", ""))
    return "\n".join([
        "DUBLAJ-UPDATE-V1",
        str(int(m.get("kod", 0))),
        str(m.get("ad", "")),
        str(m.get("url", "")),
        str(m.get("sha256", "")),
        "true" if m.get("zorunlu", True) else "false",
        str(m.get("yayin", "")),
        hashlib.sha256(notlar.encode("utf-8")).hexdigest(),
    ])


def main() -> int:
    if len(sys.argv) != 4:
        print(__doc__)
        return 2
    taslak = json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))
    ozel = sys.argv[2]
    metin = imza_metni(taslak).encode("utf-8")
    p = subprocess.run(["openssl", "dgst", "-sha256", "-sign", ozel], input=metin, capture_output=True)
    if p.returncode != 0:
        print("openssl hatası:", p.stderr.decode("utf-8", "ignore"))
        return 1
    imza = base64.b64encode(p.stdout).decode("ascii")
    cikti = {
        "surum": 1,
        "kod": int(taslak.get("kod", 0)),
        "ad": str(taslak.get("ad", "")),
        "url": str(taslak.get("url", "")),
        "sha256": str(taslak.get("sha256", "")),
        "zorunlu": bool(taslak.get("zorunlu", True)),
        "yayin": str(taslak.get("yayin", "")),
        "notlar": str(taslak.get("notlar", "")),
        "imza": imza,
    }
    Path(sys.argv[3]).write_text(json.dumps(cikti, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"update.json imzalandı: {sys.argv[3]} (kod {cikti['kod']}, {len(imza)} karakter imza)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
