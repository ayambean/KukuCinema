"""Android 9 playback, server availability and network recovery tests. No TV connection required."""
from pathlib import Path
import argparse
import os
import subprocess
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
os.chdir(root)
options = argparse.ArgumentParser(description=__doc__)
options.add_argument('--share', action='store_true')
args = options.parse_args()
version = ET.parse('app/AndroidManifest.xml').getroot().get('{http://schemas.android.com/apk/res/android}versionName')
share = args.share or version.endswith('-share')
classes = root / ('build/share-android/classes' if share else 'build/classes')
jdk = Path(os.environ['JAVA_HOME']) if os.environ.get('JAVA_HOME') else next((root/'.runtime/jdk').glob('*/Contents/Home'))
cp = os.pathsep.join([str(classes), *(str(p) for p in sorted((root/'build/tv-ui-deps').glob('*.jar')))])
out = root / ('build/share-network-runtime-tests' if share else 'build/network-runtime-tests')
out.mkdir(exist_ok=True)
tests = ['NetworkRecoveryRuntimeTest', 'PlaybackConnectionTest', 'PlaybackNoticeLayoutTest']
maven = os.environ.get('KUKU_MAVEN_REPO', '/tmp/tcl-tv-tools/m2' if Path('/tmp/tcl-tv-tools/m2').is_dir() else str(Path.home()/'.m2/repository'))
subprocess.run([str(jdk/'bin/javac'), '-encoding', 'UTF-8', '-cp', cp, '-d', str(out),
                *('tests/tv-ui/'+name+'.java' for name in tests)], check=True)
subprocess.run([str(jdk/'bin/java'), '-Djava.awt.headless=true',
                '-Drobolectric.dependency.repo.url=https://repo.maven.apache.org/maven2', '-Dmaven.repo.local='+maven,
                '-cp', str(out)+os.pathsep+cp, 'org.junit.runner.JUnitCore',
                *('cn.family.cinema.'+name for name in tests)], check=True)
