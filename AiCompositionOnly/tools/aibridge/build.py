"""Builds app/src/main/assets/aiunit_bridge.dex: the two AIUnit subclasses the camera process loads
(AiCompositionCloud). The com.oplus.aiunit.core placeholders only satisfy the compiler; the camera
provides the real classes, so only local/jiege/aiunit goes into the dex.

  python build.py

The d8 / android.jar pair is pinned to the project's compileSdk (read from app/build.gradle.kts,
overridable with AIBRIDGE_API) so a machine holding several SDK versions cannot mix a 35 javac
classpath with a 37 d8.
"""
import glob
import os
import re
import shutil
import subprocess
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, "..", ".."))
ASSET = os.path.join(ROOT, "app", "src", "main", "assets", "aiunit_bridge.dex")
SDK = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME") or os.path.join(os.environ.get("LOCALAPPDATA", ""), "Android", "Sdk")


def compile_sdk():
    override = os.environ.get("AIBRIDGE_API")
    if override and override.strip().isdigit():
        return int(override.strip())
    try:
        with open(os.path.join(ROOT, "app", "build.gradle.kts"), encoding="utf-8") as source:
            match = re.search(r"compileSdk\s*=\s*(\d+)", source.read())
        if match:
            return int(match.group(1))
    except OSError:
        pass
    return 35


API = compile_sdk()


def version_key(path):
    numbers = re.findall(r"\d+", os.path.basename(path))
    return tuple(int(part) for part in numbers)


def build_tools_dir():
    candidates = sorted(glob.glob(os.path.join(SDK, "build-tools", "*")), key=version_key)
    for path in candidates:
        if os.path.basename(path).split(".")[0] == str(API) and os.path.isdir(path):
            return path
    return candidates[-1] if candidates else ""


def android_jar():
    exact = os.path.join(SDK, "platforms", "android-" + str(API), "android.jar")
    if os.path.isfile(exact):
        return exact
    candidates = sorted(glob.glob(os.path.join(SDK, "platforms", "android-*", "android.jar")), key=version_key)
    return candidates[-1] if candidates else ""


BUILD_TOOLS = build_tools_dir()
ANDROID_JAR = android_jar()
D8 = os.path.join(BUILD_TOOLS, "d8.bat" if os.name == "nt" else "d8")

if not os.path.isfile(ANDROID_JAR) or not os.path.isfile(D8):
    raise SystemExit("android SDK incomplete: jar=%s d8=%s (set ANDROID_SDK_ROOT)" % (ANDROID_JAR, D8))

print("aibridge: api=%d tools=%s jar=%s" % (API, BUILD_TOOLS, ANDROID_JAR))

work = tempfile.mkdtemp(prefix="aibridge_")
try:
    classes = os.path.join(work, "classes")
    os.makedirs(classes)
    sources = glob.glob(os.path.join(HERE, "src", "**", "*.java"), recursive=True)
    subprocess.check_call(["javac", "-source", "17", "-target", "17", "-classpath", ANDROID_JAR, "-d", classes] + sources)
    bridge = glob.glob(os.path.join(classes, "local", "jiege", "aiunit", "*.class"))
    if not bridge:
        raise SystemExit("no local/jiege/aiunit classes were compiled")
    out = os.path.join(work, "dex")
    os.makedirs(out)
    os.makedirs(os.path.dirname(ASSET), exist_ok=True)
    subprocess.check_call([D8, "--min-api", "28", "--output", out, "--lib", ANDROID_JAR] + bridge)
    shutil.copyfile(os.path.join(out, "classes.dex"), ASSET)
    print("wrote", os.path.normpath(ASSET), os.path.getsize(ASSET), "bytes")
finally:
    shutil.rmtree(work, ignore_errors=True)
