"""Run the repository's Gradle verification tasks with this Python interpreter."""
import argparse
import os
from pathlib import Path
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]


def jdk():
    if 'JIXUE_JDK' in os.environ:
        return Path(os.environ['JIXUE_JDK'])
    home = Path(os.environ.get('JAVA_HOME', ''))
    if (home / 'release').is_file() and 'JAVA_VERSION="25' in (home / 'release').read_text('utf8'):
        return home
    if os.name == 'nt':
        candidates = sorted(Path(os.environ['ProgramFiles'], 'Java').glob('jdk-25*'))
        if candidates:
            return candidates[-1]
    return home


def gradle(*args):
    # A source ZIP extracted on Windows may not retain the POSIX executable bit.
    wrapper = [str(ROOT / 'gradlew.bat')] if os.name == 'nt' else ['sh', str(ROOT / 'gradlew')]
    env = os.environ.copy()
    home = jdk()
    if (home / 'bin').is_dir():
        env['JAVA_HOME'] = str(home.resolve())
    return subprocess.call([*wrapper, '--console=plain', f'-Ppython={sys.executable}', *args],
                           env=env, cwd=ROOT)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('scope', nargs='?', default='auto', choices=['auto', 'full', 'docs'])
    parser.add_argument('--offline', action='store_true')
    args = parser.parse_args()
    tasks = ['checkDocs' if args.scope == 'docs' else 'verifyMod']
    if args.scope == 'full':
        tasks.append('--rerun-tasks')
    if args.offline:
        tasks.append('--offline')
    sys.exit(gradle(*tasks))
