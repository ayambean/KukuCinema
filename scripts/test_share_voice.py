from pathlib import Path
import os,subprocess
root=Path(__file__).resolve().parents[1];os.chdir(root);jdk=Path(os.environ['JAVA_HOME']) if os.environ.get('JAVA_HOME') else next((root/'.runtime/jdk').glob('*/Contents/Home'))
cp=os.pathsep.join([str(root/'build/share-android/classes'),*(str(p) for p in sorted((root/'build/tv-ui-deps').glob('*.jar')))])
out=root/'build/share-voice-tests';out.mkdir(exist_ok=True)
subprocess.run([str(jdk/'bin/javac'),'-encoding','UTF-8','-cp',cp,'-d',str(out),'tests/share-ui/ShareAnnouncementTest.java','tests/share-ui/TvPlatformTest.java'],check=True)
subprocess.run([str(jdk/'bin/java'),'-Djava.awt.headless=true','-Drobolectric.dependency.repo.url=https://repo.maven.apache.org/maven2','-Dmaven.repo.local=/tmp/tcl-tv-tools/m2','-cp',str(out)+os.pathsep+cp,'org.junit.runner.JUnitCore','cn.family.cinema.ShareAnnouncementTest','cn.family.cinema.TvPlatformTest'],check=True)
