#!/usr/bin/env python3
"""Obrix Dublaj simgesi: koyu mavi zemin + turuncu mikrofon + iki konuşma dalgası.
Yalnız PIL. Çıktı: app/res/mipmap-<dp>/ikon.png"""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

N = 1024
KOK = Path(__file__).resolve().parent.parent
BOYUTLAR = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}


def kar(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


def yap():
    img = Image.new("RGB", (N, N), (10, 16, 30))
    d = ImageDraw.Draw(img)
    for y in range(N):
        d.line([(0, y), (N, y)], fill=kar((12, 20, 38), (26, 42, 74), y / (N - 1)))

    # yuvarlak köşe maskesi
    maske = Image.new("L", (N, N), 0)
    ImageDraw.Draw(maske).rounded_rectangle([0, 0, N - 1, N - 1], radius=200, fill=255)

    # arka halka
    d.ellipse([180, 180, 844, 844], fill=(20, 33, 58), outline=(40, 62, 104), width=10)

    # film şeridi (üstte)
    d.rounded_rectangle([250, 190, 774, 320], radius=28, fill=(16, 26, 46), outline=(48, 72, 118), width=8)
    for i in range(6):
        x = 286 + i * 78
        d.rounded_rectangle([x, 214, x + 46, 250], radius=8, fill=(245, 158, 11) if i % 2 == 0 else (56, 189, 248))
        d.rounded_rectangle([x, 264, x + 46, 296], radius=8, fill=(56, 189, 248) if i % 2 == 0 else (245, 158, 11))

    # mikrofon gövdesi
    d.rounded_rectangle([432, 350, 592, 620], radius=80, fill=(245, 158, 11))
    d.rounded_rectangle([432, 350, 592, 620], radius=80, outline=(251, 191, 36), width=10)
    for i in range(3):
        y = 400 + i * 66
        d.line([(462, y), (562, y)], fill=(120, 62, 6), width=14)

    # askı
    d.arc([352, 470, 672, 700], start=10, end=170, fill=(232, 238, 249), width=26)
    d.line([(512, 690), (512, 760)], fill=(232, 238, 249), width=26)
    d.rounded_rectangle([420, 748, 604, 782], radius=16, fill=(232, 238, 249))

    # konuşma dalgaları
    for i, r in enumerate((120, 170)):
        renk = (56, 189, 248) if i == 0 else (125, 211, 252)
        d.arc([330 - r // 2, 330 - r // 2, 694 + r // 2, 694 + r // 2], start=200, end=250, fill=renk, width=18)
        d.arc([330 - r // 2, 330 - r // 2, 694 + r // 2, 694 + r // 2], start=290, end=340, fill=renk, width=18)

    # hafif parlama
    parlak = Image.new("RGB", (N, N), (0, 0, 0))
    ImageDraw.Draw(parlak).ellipse([300, 260, 760, 560], fill=(255, 170, 60))
    parlak = parlak.filter(ImageFilter.GaussianBlur(90))
    img = Image.blend(img, Image.composite(parlak, img, parlak.convert("L")), 0.20)

    # maskeyi uygula → RGBA
    rgba = img.convert("RGBA")
    rgba.putalpha(maske)
    return rgba


def main():
    base = yap()
    for ad, px in BOYUTLAR.items():
        d = KOK / "app" / "res" / f"mipmap-{ad}"
        d.mkdir(parents=True, exist_ok=True)
        base.resize((px, px), Image.LANCZOS).save(d / "ikon.png")
        print("yazıldı", d / "ikon.png", px)


if __name__ == "__main__":
    main()
