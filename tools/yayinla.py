#!/usr/bin/env python3
"""Sürüm yayınla: APK derle → GitHub Release oluştur → APK yükle → imzalı update.json
üret (draft + sha256 + imza) → depoya it.

Kullanım:
  python3 tools/yayinla.py --notlar "• madde 1\n• madde 2" [--apk-atla] [--model]
"""
import argparse
import hashlib
import json
import re
import subprocess
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

KOK = Path(__file__).resolve().parent.parent
REPO = "Obrix-rgb/obrix-dublaj"
MODEL = Path("/home/agora/dublaj/mdx/UVR-MDX-NET-Inst_HQ_3.onnx")


def calistir(komut, **kw):
    print("+", " ".join(komut))
    return subprocess.run(komut, cwd=KOK, check=True, **kw)


def jeton_oku():
    return (Path.home() / ".gh_tok").read_text().strip()


def api(yol, yontem="GET", veri=None, ham=None, icerik="application/json"):
    tam = yol if yol.startswith("http") else ("https://api.github.com" + yol)
    istek = urllib.request.Request(tam, method=yontem)
    istek.add_header("Authorization", "token " + jeton_oku())
    istek.add_header("Accept", "application/vnd.github+json")
    istek.add_header("User-Agent", "obrix-dublaj-yayinla")
    if veri is not None:
        ham = json.dumps(veri).encode("utf-8")
    if ham is not None:
        istek.add_header("Content-Type", icerik)
        istek.data = ham if isinstance(ham, (bytes, bytearray)) else ham.encode("utf-8")
    try:
        with urllib.request.urlopen(istek, timeout=300) as y:
            govde = y.read()
            return y.status, (json.loads(govde) if govde else None)
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "ignore")


def varlik_yukle(release_id, dosya: Path):
    ad = dosya.name
    durum, mevcut = api(f"/repos/{REPO}/releases/{release_id}/assets")
    if durum == 200 and isinstance(mevcut, list):
        for a in mevcut:
            if a.get("name") == ad:
                api(f"/repos/{REPO}/releases/assets/{a['id']}", "DELETE")
                break
    boyut = dosya.stat().st_size
    istek = urllib.request.Request(
        f"https://uploads.github.com/repos/{REPO}/releases/{release_id}/assets?name={ad}",
        data=dosya.read_bytes(), method="POST")
    istek.add_header("Authorization", "token " + jeton_oku())
    istek.add_header("Content-Type", "application/octet-stream")
    istek.add_header("Content-Length", str(boyut))
    istek.add_header("User-Agent", "obrix-dublaj-yayinla")
    for d in range(3):
        try:
            with urllib.request.urlopen(istek, timeout=900) as y:
                return json.loads(y.read())
        except Exception as e:  # noqa
            print("yükleme hatası:", e, "— tekrar")
            time.sleep(3)
    raise RuntimeError("varlık yüklenemedi: " + ad)


def surum_al():
    manifest = (KOK / "app/AndroidManifest.xml").read_text(encoding="utf-8")
    kod = int(re.search(r'android:versionCode="(\d+)"', manifest).group(1))
    ad = re.search(r'android:versionName="([^"]+)"', manifest).group(1)
    return kod, ad


def model_yayinla():
    etiket = "model-v1"
    durum, rel = api(f"/repos/{REPO}/releases/tags/{etiket}")
    if durum == 404:
        durum, rel = api(f"/repos/{REPO}/releases", "POST", {
            "tag_name": etiket, "name": "Ayrım modeli (UVR-MDX-NET-Inst_HQ_3)",
            "body": "MDX-Net konuşma/arka plan ayrım modeli. Uygulama ilk kullanımda indirir.",
            "draft": False, "prerelease": True})
    if durum >= 400:
        print("Model release hatası:", durum, rel)
        return 1
    v = varlik_yukle(rel["id"], MODEL)
    print("model yüklendi:", v.get("browser_download_url"))
    return 0


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--notlar", default="")
    ap.add_argument("--apk", default="")
    ap.add_argument("--apk-atla", action="store_true")
    ap.add_argument("--model", action="store_true", help="ayrım modelini de model-v1 release'ine yükle")
    ap.add_argument("--zorunlu", default="true")
    args = ap.parse_args()

    if args.model:
        return model_yayinla()

    kod, ad = surum_al()
    print(f"sürüm {ad} (kod {kod})")
    apk = Path(args.apk) if args.apk else Path(f"/home/agora/ObrixDublaj-{ad}.apk")
    if args.apk_atla and apk.exists():
        print("derleme atlandı:", apk)
    else:
        calistir(["./build.sh", str(apk)])
    sha = hashlib.sha256(apk.read_bytes()).hexdigest()
    print("APK sha256:", sha)

    etiket = f"v{ad}"
    durum, rel = api(f"/repos/{REPO}/releases/tags/{etiket}")
    if durum == 404:
        durum, rel = api(f"/repos/{REPO}/releases", "POST", {
            "tag_name": etiket, "name": f"Obrix Dublaj {ad}",
            "body": args.notlar or f"Obrix Dublaj {ad}", "draft": False, "prerelease": False})
    if durum >= 400:
        print("Release hatası:", durum, rel)
        return 1
    release_id = rel["id"]
    v = varlik_yukle(release_id, apk)
    print("APK yüklendi:", v.get("browser_download_url"))

    url = f"https://github.com/{REPO}/releases/download/{etiket}/{apk.name}"
    taslak = {
        "kod": kod, "ad": ad, "url": url, "sha256": sha,
        "zorunlu": args.zorunlu == "true",
        "yayin": time.strftime("%Y-%m-%d"),
        "notlar": args.notlar or f"Obrix Dublaj {ad}",
    }
    gecici = KOK / "docs" / "update-taslak.json"
    gecici.write_text(json.dumps(taslak, ensure_ascii=False, indent=2), encoding="utf-8")
    calistir([sys.executable, "tools/guncelleme_imzala.py", str(gecici),
              "keys/guncelleme-ozel.pem", "update.json"])
    varlik_yukle(release_id, KOK / "update.json")

    # depoya it
    calistir(["git", "-c", "user.email=obrix@example.com", "-c", "user.name=Obrix", "add", "-A"])
    try:
        calistir(["git", "-c", "user.email=obrix@example.com", "-c", "user.name=Obrix",
                  "commit", "-m", f"sürüm {ad} (kod {kod})"])
    except subprocess.CalledProcessError:
        print("(yeni commit yok)")
    calistir(["git", "push", f"https://{jeton_oku()}@github.com/{REPO}.git", "HEAD:main"])
    print("tamam: v" + ad)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
