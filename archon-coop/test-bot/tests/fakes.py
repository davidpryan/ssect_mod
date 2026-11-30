"""Fake game installs, fake mods and a fake two-copy game for the tests. No Starsector needed."""

import json
import os
import plistlib
import stat
import zipfile

MAC_SCRIPT = """#!/bin/sh
# Starsector macOS launcher (shape of the real one)
cd "$(dirname "$0")"
cd ../Resources/Java
../../Home/bin/java -XstartOnFirstThread -Djava.library.path=../../Resources/Java/native/macosx \\
  -Xms1536m -Xmx1536m -Xss2048k \\
  -classpath ../../Resources/Java/janino.jar:../../Resources/Java/starfarer.api.jar:../../Resources/Java/starfarer_obf.jar:../../Resources/Java/fs.common_obf.jar \\
  -Dcom.fs.starfarer.settings.paths.saves=../../../saves \\
  -Dcom.fs.starfarer.settings.paths.screenshots=../../../screenshots \\
  -Dcom.fs.starfarer.settings.paths.mods=../../../mods \\
  -Dcom.fs.starfarer.settings.paths.logs=. \\
  -Dcoop.hostPort=9999 \\
  com.fs.starfarer.StarfarerLauncher "$@"
"""


def write(path, text, mode=None):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        handle.write(text)
    if mode:
        os.chmod(path, mode)
    return path


def fixture_folder(root, name):
    """The path of a new fixture folder `name` under `root`, refusing a case-only clash.

    macOS volumes (william's RC9 checkout) are case-insensitive: `starsector` and `Starsector`
    under one root are the same folder there, so two fixtures would silently merge and a test that
    passes on Linux would fail on the Mac. This check runs on every filesystem, so a fixture that
    would collide is caught on Linux too. Reusing the exact same name is allowed.
    """
    if os.path.isdir(root):
        for existing in os.listdir(root):
            if existing != name and existing.lower() == name.lower():
                raise AssertionError(
                    f"fixture folder {name!r} differs only by case from {existing!r} under {root}; "
                    "they are one folder on a case-insensitive filesystem: give each fixture its own root")
    return os.path.join(root, name)


def case_only_clashes(paths):
    """Pairs of paths in `paths` that differ only by letter case (one path on macOS)."""
    seen, clashes = {}, []
    for path in paths:
        key = os.path.normcase(os.path.normpath(path)).lower()
        other = seen.setdefault(key, path)
        if other != path:
            clashes.append((other, path))
    return clashes


def _jar(path, strings=()):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with zipfile.ZipFile(path, "w") as jar:
        body = b"\xca\xfe\xba\xbe" + b"".join(s.encode() + b"\0" for s in strings)
        jar.writestr("com/fs/starfarer/Thing.class", body)


def mac_app(root, name="Starsector.app", script=MAC_SCRIPT, strings=("launchDirect",)):
    app = fixture_folder(root, name)
    contents = os.path.join(app, "Contents")
    os.makedirs(os.path.join(contents, "MacOS"), exist_ok=True)
    with open(os.path.join(contents, "Info.plist"), "wb") as handle:
        plistlib.dump({"CFBundleExecutable": "starsector_mac.sh", "CFBundleName": "Starsector"}, handle)
    write(os.path.join(contents, "MacOS", "starsector_mac.sh"), script, mode=0o755)
    java_dir = os.path.join(contents, "Resources", "Java")
    os.makedirs(java_dir, exist_ok=True)
    _jar(os.path.join(java_dir, "starfarer.api.jar"))
    _jar(os.path.join(java_dir, "starfarer_obf.jar"), strings)
    java = write(os.path.join(contents, "Home", "bin", "java"), "#!/bin/sh\necho fake\n", mode=0o755)
    os.chmod(java, os.stat(java).st_mode | stat.S_IEXEC)
    return app


def plist_app(root, name="Starsector.app"):
    app = fixture_folder(root, name)
    contents = os.path.join(app, "Contents")
    os.makedirs(os.path.join(contents, "MacOS"), exist_ok=True)
    with open(os.path.join(contents, "MacOS", "JavaAppLauncher"), "wb") as handle:
        handle.write(b"\xcf\xfa\xed\xfe\0\0binary")
    info = {"CFBundleExecutable": "JavaAppLauncher", "JVMMainClassName": "com.fs.starfarer.StarfarerLauncher",
            "JVMOptions": ["-Xmx2g", "-Dcom.fs.starfarer.settings.paths.mods=$APP_ROOT/mods"],
            "JVMClassPath": ["$JAVAROOT/starfarer.api.jar", "$JAVAROOT/starfarer_obf.jar"]}
    with open(os.path.join(contents, "Info.plist"), "wb") as handle:
        plistlib.dump(info, handle)
    java_dir = os.path.join(contents, "Java")
    _jar(os.path.join(java_dir, "starfarer.api.jar"))
    _jar(os.path.join(java_dir, "starfarer_obf.jar"))
    return app


def linux_install(root):
    folder = fixture_folder(root, "starsector")
    write(os.path.join(folder, "starsector.sh"), """#!/bin/sh
./jre_linux/bin/java -server -Xms1536m -Xmx1536m -Djava.library.path=./native/linux \\
  -Dcom.fs.starfarer.settings.paths.saves=./saves -Dcom.fs.starfarer.settings.paths.mods=./mods \\
  -classpath janino.jar:starfarer.api.jar:starfarer_obf.jar com.fs.starfarer.StarfarerLauncher
""", mode=0o755)
    _jar(os.path.join(folder, "starfarer.api.jar"))
    write(os.path.join(folder, "jre_linux", "bin", "java"), "#!/bin/sh\n", mode=0o755)
    return folder


def windows_install(root):
    folder = fixture_folder(root, "Starsector")
    os.makedirs(os.path.join(folder, "starsector-core"), exist_ok=True)
    write(os.path.join(folder, "vmparams"),
          "java.exe -XX:CompilerThreadPriority=1 -Xms1536m -Xmx1536m -Djava.library.path=native\\windows "
          "-classpath janino.jar;starfarer.api.jar;starfarer_obf.jar "
          "-Dcom.fs.starfarer.settings.paths.mods=..\\mods com.fs.starfarer.StarfarerLauncher\n")
    _jar(os.path.join(folder, "starsector-core", "starfarer.api.jar"))
    return folder


def coop_mod(root, folder="starsector-coop", game_version="0.98a-RC8", jars=True):
    mod = os.path.join(root, folder)
    write(os.path.join(mod, "mod_info.json"), json.dumps({
        "id": "coop", "name": "Starsector Coop V1", "version": "0.2.0", "gameVersion": game_version,
        "jars": ["jars/coop.jar"]}) + "\n# trailing comment\n")
    write(os.path.join(mod, "data", "config", "settings.json"), '{"plugins": {},}\n')
    write(os.path.join(mod, "src", "main", "java", "coop", "X.java"), "class X {}\n")
    write(os.path.join(mod, ".git", "HEAD"), "ref: refs/heads/main\n")
    write(os.path.join(mod, "build", "tmp", "junk"), "x")
    if jars:
        write(os.path.join(mod, "jars", "coop.jar"), "jar")
        write(os.path.join(mod, "jars", "coop-forks.jar"), "forks")
    return mod


def plain_mod(root, folder, ident):
    mod = os.path.join(root, folder)
    write(os.path.join(mod, "mod_info.json"), json.dumps({"id": ident, "version": "1.0"}))
    write(os.path.join(mod, "data", "thing.csv"), "a,b\n")
    return mod
