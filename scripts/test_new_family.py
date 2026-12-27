"""Loopback browser integration fixture for the Android 9 parent dashboard."""
from pathlib import Path
import os, subprocess, sys
import xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1]
os.chdir(root)
sys.path.insert(0,str(root/'tests'))
from test_episodes import fixture
fixture(root/'build')
jdk=Path(os.environ['JAVA_HOME']) if os.environ.get('JAVA_HOME') else next((root/'.runtime/jdk').glob('*/Contents/Home'))
declared=ET.parse('app/AndroidManifest.xml').getroot().get('{http://schemas.android.com/apk/res/android}versionName')
share=declared.endswith('-share') or '--share' in sys.argv
apk=root/'dist'/('family-cinema-'+declared.removesuffix('-share')+'-share.apk' if share else 'family-cinema.apk')
if share:os.environ['KUKU_TEST_PNG']='build/v162-share-'
if not apk.is_file():raise SystemExit('Please build the matching APK first.')
cp=os.pathsep.join([str(root/('build/share-android/classes' if share else 'build/classes')),*(str(p) for p in sorted((root/'build/tv-ui-deps').glob('*.jar')))])
out=root/('build/new-share-tests' if share else 'build/new-family-tests');out.mkdir(exist_ok=True)
subprocess.run([str(jdk/'bin/javac'),'-encoding','UTF-8','-cp',cp,'-d',str(out),'tests/tv-ui/FamilyWorkflowTest.java','tests/tv-ui/RemoteActionsTest.java'],check=True)
subprocess.run([str(jdk/'bin/java'),'-Djava.awt.headless=true','-Dkuku.test.apk='+str(apk),'-Drobolectric.dependency.repo.url=https://repo.maven.apache.org/maven2','-Dmaven.repo.local='+os.environ.get('KUKU_MAVEN_REPO','/tmp/tcl-tv-tools/m2' if Path('/tmp/tcl-tv-tools/m2').is_dir() else str(Path.home()/'.m2/repository')),'-cp',str(out)+os.pathsep+cp,'org.junit.runner.JUnitCore','cn.family.cinema.FamilyWorkflowTest'],check=True)
