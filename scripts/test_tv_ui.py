#!/usr/bin/env python3
"""Run native Android home layout/screenshot checks without TV access or user data."""
from pathlib import Path
import os,subprocess,zipfile
root=Path(__file__).resolve().parents[1]
os.chdir(root)
jdk=next((root/'.runtime/jdk').glob('*/Contents/Home'))
deps=root/'build/tv-ui-deps'
for aar in deps.glob('*.aar'):
    with zipfile.ZipFile(aar) as z:
        if 'classes.jar' in z.namelist():(deps/(aar.stem+'-classes.jar')).write_bytes(z.read('classes.jar'))
cp=os.pathsep.join(map(str,sorted(deps.glob('*.jar'))))
out=root/'build/tv-ui-classes';out.mkdir(exist_ok=True)
subprocess.run([str(jdk/'bin/javac'),'-encoding','UTF-8','-cp',cp,'-d',str(out),'app/src/cn/family/cinema/AddressQr.java','app/src/cn/family/cinema/TvParentHub.java','tests/tv-ui/ParentHubTest.java','app/src/cn/family/cinema/TvNotice.java','app/src/cn/family/cinema/TvHint.java','app/src/cn/family/cinema/TvPrompt.java','app/src/cn/family/cinema/TvWebPrompts.java','tests/tv-ui/TvPromptLayoutTest.java','app/src/cn/family/cinema/TvRestView.java','tests/tv-ui/RestLayoutTest.java','app/src/cn/family/cinema/StoryNumberBadge.java','app/src/cn/family/cinema/TvScrollGrid.java','app/src/cn/family/cinema/TvHistoryList.java','app/src/cn/family/cinema/StoryLandscape.java','app/src/cn/family/cinema/TvKidsView.java','app/src/cn/family/cinema/TvHomeView.java','tests/tv-ui/KidsLayoutTest.java','tests/tv-ui/TvHomeLayoutTest.java','app/src/cn/family/cinema/TvEpisodeView.java','tests/tv-ui/TvEpisodeLayoutTest.java'],check=True)
subprocess.run([str(jdk/'bin/java'),'-Djava.awt.headless=true','-Drobolectric.dependency.repo.url=https://repo.maven.apache.org/maven2','-Dmaven.repo.local=/tmp/tcl-tv-tools/m2', '-cp',str(out)+os.pathsep+cp,'org.junit.runner.JUnitCore','cn.family.cinema.ParentHubTest','cn.family.cinema.RestLayoutTest','cn.family.cinema.TvPromptLayoutTest','cn.family.cinema.KidsLayoutTest','cn.family.cinema.TvHomeLayoutTest','cn.family.cinema.TvEpisodeLayoutTest'],check=True)
