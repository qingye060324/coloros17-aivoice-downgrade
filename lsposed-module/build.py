#!/usr/bin/env python3
"""Build script for the com.antigravity.aivoicesigfix LSPosed module."""

import argparse
import glob
import os
import shutil
import subprocess
import zipfile

ROOT = os.path.dirname(os.path.abspath(__file__))
BUILD = os.path.join(ROOT, "build")
CLASSES = os.path.join(BUILD, "classes")
DEX = os.path.join(BUILD, "dex")


def find_java_bin():
    candidates = []
    java_home = os.environ.get("JAVA_HOME")
    if java_home:
        candidates.append(os.path.join(java_home, "bin"))
    candidates.extend(glob.glob(r"C:\Program Files\Eclipse Adoptium\jdk-*\bin"))
    candidates.extend(glob.glob(r"C:\Program Files\Java\jdk-*\bin"))
    for c in candidates:
        if os.path.isfile(os.path.join(c, "javac.exe")) or os.path.isfile(os.path.join(c, "javac")):
            return c
    which_javac = shutil.which("javac")
    if which_javac:
        return os.path.dirname(which_javac)
    raise FileNotFoundError("Could not find JDK (set JAVA_HOME).")


def find_sdk():
    for env in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        p = os.environ.get(env)
        if p and os.path.isdir(p):
            return p
    local = os.environ.get("LOCALAPPDATA")
    if local:
        p = os.path.join(local, "Android", "Sdk")
        if os.path.isdir(p):
            return p
    home = os.path.expanduser("~")
    for p in (os.path.join(home, "Android", "Sdk"), os.path.join(home, "Library", "Android", "sdk")):
        if os.path.isdir(p):
            return p
    raise FileNotFoundError("Could not find Android SDK (set ANDROID_HOME or ANDROID_SDK_ROOT).")


def pick_tool(directory, name):
    for ext in ("", ".exe", ".bat"):
        p = os.path.join(directory, name + ext)
        if os.path.isfile(p):
            return p
    raise FileNotFoundError(f"Tool '{name}' not found in {directory}")


def latest_subdir(parent):
    dirs = [d for d in glob.glob(os.path.join(parent, "*")) if os.path.isdir(d)]
    if not dirs:
        raise FileNotFoundError(f"No versions found in {parent}")
    def ver_key(path):
        parts = os.path.basename(path).replace("android-", "").split(".")
        return tuple(int(x) if x.isdigit() else 0 for x in parts)
    return sorted(dirs, key=ver_key)[-1]


def run(args):
    print("RUN:", " ".join(args))
    p = subprocess.run(args, capture_output=True)
    if p.stdout:
        print(p.stdout.decode("utf-8", errors="replace").strip())
    if p.stderr:
        print(p.stderr.decode("utf-8", errors="replace").strip())
    if p.returncode != 0:
        raise SystemExit(p.returncode)
    return p


def main():
    parser = argparse.ArgumentParser(description="Build com.antigravity.aivoicesigfix APK.")
    parser.add_argument("--ks", help="Optional existing keystore path (password 'android', alias 'key0').")
    args = parser.parse_args()

    java_bin = find_java_bin()
    sdk = find_sdk()
    bt = latest_subdir(os.path.join(sdk, "build-tools"))
    platform = latest_subdir(os.path.join(sdk, "platforms"))
    android_jar = os.path.join(platform, "android.jar")
    if not os.path.isfile(android_jar):
        raise FileNotFoundError(f"android.jar not found in {platform}")

    javac = pick_tool(java_bin, "javac")
    keytool = pick_tool(java_bin, "keytool")
    aapt2 = pick_tool(bt, "aapt2")
    d8 = pick_tool(bt, "d8")
    zipalign = pick_tool(bt, "zipalign")
    apksigner = pick_tool(bt, "apksigner")
    dexdump = pick_tool(bt, "dexdump")

    if os.path.exists(BUILD):
        shutil.rmtree(BUILD)
    os.makedirs(CLASSES, exist_ok=True)
    os.makedirs(DEX, exist_ok=True)

    # 1. Compile stubs + hook source
    java_files = sorted(
        glob.glob(os.path.join(ROOT, "stubs", "**", "*.java"), recursive=True)
        + glob.glob(os.path.join(ROOT, "src", "**", "*.java"), recursive=True)
    )
    run([javac, "--release", "11", "-encoding", "UTF-8", "-cp", android_jar, "-d", CLASSES] + java_files)

    # 2. Dex ONLY the hook classes (never include de/robv stubs!)
    hook_classes = sorted(glob.glob(os.path.join(CLASSES, "com", "antigravity", "aivoicesigfix", "*.class")))
    assert hook_classes, "No hook classes compiled!"
    run([d8, "--min-api", "26", "--output", DEX] + hook_classes)

    # 3. Verify no stub classes leaked into classes.dex
    dex_path = os.path.join(DEX, "classes.dex")
    p = run([dexdump, "-f", dex_path])
    stdout_text = p.stdout.decode("utf-8", errors="replace")
    descs = [line.strip() for line in stdout_text.splitlines() if "Class descriptor" in line]
    print("DEX classes:", descs)
    assert descs, "No classes in dex!"
    assert all("Lcom/antigravity/aivoicesigfix/" in d for d in descs), f"Unexpected class in dex: {descs}"
    assert not any("Lde/robv/" in d for d in descs), f"Stub class leaked into dex: {descs}"

    # 4. Compile & link resources + manifest + assets
    res_zip = os.path.join(BUILD, "res.zip")
    unsigned_apk = os.path.join(BUILD, "unsigned.apk")
    run([aapt2, "compile", os.path.join(ROOT, "res", "values", "arrays.xml"), "-o", res_zip])
    run([
        aapt2, "link", "-I", android_jar,
        "--manifest", os.path.join(ROOT, "AndroidManifest.xml"),
        "-A", os.path.join(ROOT, "assets"),
        "-o", unsigned_apk, res_zip,
    ])

    # 5. Add classes.dex
    with zipfile.ZipFile(unsigned_apk, "a", compression=zipfile.ZIP_DEFLATED) as zf:
        zf.write(dex_path, arcname="classes.dex")
    with zipfile.ZipFile(unsigned_apk, "r") as zf:
        names = zf.namelist()
        assert "classes.dex" in names and "assets/xposed_init" in names

    # 6. Align
    aligned_apk = os.path.join(BUILD, "aligned.apk")
    run([zipalign, "-f", "4", unsigned_apk, aligned_apk])

    # 7. Sign with provided keystore or create a local debug keystore
    if args.ks:
        ks = os.path.abspath(args.ks)
        if not os.path.isfile(ks):
            raise FileNotFoundError(f"Keystore not found: {ks}")
    else:
        ks = os.path.join(BUILD, "debug.jks")
        run([
            keytool, "-genkeypair", "-keystore", ks, "-storepass", "android",
            "-alias", "key0", "-keypass", "android", "-keyalg", "RSA", "-keysize", "2048",
            "-validity", "10000", "-dname", "CN=AiVoiceSigFix,O=Local,C=CN",
        ])

    final_apk = os.path.join(BUILD, "aivoicesigfix.apk")
    run([
        apksigner, "sign", "--ks", ks, "--ks-pass", "pass:android",
        "--key-pass", "pass:android", "--out", final_apk, aligned_apk,
    ])
    run([apksigner, "verify", "--verbose", final_apk])
    print(f"SUCCESS: {final_apk} ({os.path.getsize(final_apk)} bytes)")


if __name__ == "__main__":
    main()
