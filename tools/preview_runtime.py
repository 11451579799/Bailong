"""Launch the project's NeoForge client in a dedicated studio game directory."""
import os
from pathlib import Path
import subprocess
import sys
import tomllib

from tools.dev import ROOT, jdk

# Optional shader inputs only. The default preview requires no launcher instance.
HOME = Path(os.getenv('MC_HOME', r'D:\minecraft\.minecraft')).resolve()
INSTANCE = HOME / 'versions' / os.getenv('MC_VERSION_DIR', '26.4.1-NeoForge_26.4.1.7-beta')


def mod_jar():
    metadata = ROOT / 'src/main/resources/META-INF/neoforge.mods.toml'
    version = tomllib.loads(metadata.read_text('utf8'))['mods'][0]['version']
    return ROOT / f'jixue-boss-neoforge-{version}.jar'


def run_client(game, jvm, log, timeout, env=None):
    wrapper = [str(ROOT / 'gradlew.bat')] if os.name == 'nt' else ['sh', str(ROOT / 'gradlew')]
    env = dict(os.environ if env is None else env)
    home = jdk()
    if (home / 'bin').is_dir():
        env['JAVA_HOME'] = str(home.resolve())
    options = ['-Xmx3100m', '-Dfile.encoding=UTF-8', '-Dhttps.proxyHost=127.0.0.1',
               '-Dhttps.proxyPort=1', *jvm]
    cmd = [*wrapper, '--console=plain', f'-Ppython={sys.executable}', 'runClient',
           f'-PstudioDir={game.resolve()}', '-PstudioJvm=' + '~'.join(options)]
    with log.open('wb') as out:
        return subprocess.run(cmd, cwd=ROOT, env=env, stdout=out, stderr=subprocess.STDOUT, timeout=timeout)
