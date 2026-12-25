#!/usr/bin/env python3
"""Pack the KSU/SukiSU/Magisk module template (optionally embedding the 16.3.10 APK & .so files)."""

import argparse
import os
import zipfile

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
KSU_DIR = os.path.join(REPO_ROOT, "ksu-module")

TEXT_EXTS = {".prop", ".sh", ".xml", ".toml", ".md"}
TEXT_NAMES = {"update-binary", "updater-script"}


def add_ksu_template(zf):
    for root, dirs, files in os.walk(KSU_DIR):
        dirs.sort()
        files.sort()
        for fname in files:
            full = os.path.join(root, fname)
            arc = os.path.relpath(full, KSU_DIR).replace(os.sep, "/")
            ext = os.path.splitext(fname)[1].lower()
            with open(full, "rb") as f:
                data = f.read()
            if ext in TEXT_EXTS or fname in TEXT_NAMES:
                data = data.replace(b"\r\n", b"\n")
            zi = zipfile.ZipInfo(arc)
            zi.compress_type = zipfile.ZIP_DEFLATED
            if arc in ("customize.sh", "META-INF/com/google/android/update-binary"):
                zi.external_attr = 0o100755 << 16
            else:
                zi.external_attr = 0o100644 << 16
            zf.writestr(zi, data)


def embed_apk_and_libs(zf, apk_path):
    if not os.path.isfile(apk_path):
        raise FileNotFoundError(f"APK not found: {apk_path}")
    arc_apk = "system/product/priv-app/ColorAccessibilityAssistant/ColorAccessibilityAssistant.apk"
    zf.write(apk_path, arcname=arc_apk, compress_type=zipfile.ZIP_STORED)

    so_count = 0
    with zipfile.ZipFile(apk_path, "r") as apk_zf:
        for name in apk_zf.namelist():
            if name.startswith("lib/arm64-v8a/") and name.endswith(".so"):
                so_name = os.path.basename(name)
                arc_so = f"system/product/priv-app/ColorAccessibilityAssistant/lib/arm64/{so_name}"
                zf.writestr(arc_so, apk_zf.read(name), compress_type=zipfile.ZIP_DEFLATED)
                so_count += 1
    if so_count == 0:
        raise RuntimeError("No lib/arm64-v8a/*.so found in APK!")
    print(f"Embedded APK and {so_count} arm64 .so libraries.")


def main():
    parser = argparse.ArgumentParser(description="Pack aivoice_16310 KSU/SukiSU/Magisk module zip.")
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--apk", help="Path to AI 语音摘记 16.3.10 APK to embed into the zip.")
    group.add_argument("--template-only", action="store_true", help="Create template zip without any OEM APK/.so.")
    parser.add_argument("--out", required=True, help="Output zip path.")
    args = parser.parse_args()

    out_dir = os.path.dirname(os.path.abspath(args.out))
    os.makedirs(out_dir, exist_ok=True)

    with zipfile.ZipFile(args.out, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        add_ksu_template(zf)
        if args.apk:
            embed_apk_and_libs(zf, args.apk)

    with zipfile.ZipFile(args.out, "r") as zf:
        print(f"Created {args.out} ({os.path.getsize(args.out)} bytes) with entries:")
        for n in zf.namelist():
            print("  -", n)


if __name__ == "__main__":
    main()
