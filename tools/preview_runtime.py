"""Read the installed Fabric client without accessing launcher accounts or player worlds."""
import json
import os
from pathlib import Path

from tools.dev import ROOT, jdk

HOME = Path(os.getenv('MC_HOME', r'D:\minecraft\.minecraft')).resolve()
VERSION = os.getenv('MC_VERSION_DIR', '26.4-Fabric_0.20.1')
INSTANCE = HOME / 'versions' / VERSION


def mod_jar():
    version = json.loads((ROOT / 'src/main/resources/fabric.mod.json').read_bytes())['version']
    return ROOT / f'jixue-boss-{version}.jar'


def library_path(library):
    artifact = library.get('downloads', {}).get('artifact')
    if artifact:
        return HOME / 'libraries' / artifact['path']
    group, name, version, *classifier = library['name'].split(':')
    filename = '-'.join([name, version, *classifier]) + '.jar'
    return HOME / 'libraries' / group.replace('.', '/') / name / version / filename


def client_command(game):
    spec = json.loads((INSTANCE / f'{VERSION}.json').read_bytes())
    paths = [INSTANCE / f'{VERSION}.jar']
    for library in spec['libraries']:
        name = library['name']
        if ':natives-' in name and not name.endswith('natives-windows'):
            continue
        path = library_path(library)
        if path.is_file() and 'osx-' not in name:
            paths.append(path)
    classpath = os.pathsep.join(map(str, dict.fromkeys(paths)))
    java = jdk() / 'bin' / ('java.exe' if os.name == 'nt' else 'java')
    return [str(java.resolve()) if java.is_file() else 'java', "-Xmx3100m", "-Dfile.encoding=UTF-8",
           "--enable-native-access=ALL-UNNAMED", "--add-exports", "java.base/jdk.internal.misc=ALL-UNNAMED",
           "-Dhttps.proxyHost=127.0.0.1", "-Dhttps.proxyPort=1", "-Djava.io.tmpdir="+str(game),
           "-Dorg.lwjgl.system.SharedLibraryExtractPath="+str(game/"lwjgl"),
           "-cp", classpath, spec["mainClass"], "--version", "26.4", "--gameDir", str(game),
           "--assetsDir", str(HOME/"assets"), "--assetIndex", spec["assetIndex"]["id"],
           "--username", "JixuePreview", "--uuid", "c6a0de00-5b54-4f98-a6de-0355f340afc4",
           "--accessToken", "0", "--versionType", "release", "--width", "1280", "--height", "800"]
