#!/usr/bin/env python3
import os
import pathlib
import subprocess
import re
root=pathlib.Path(__file__).resolve().parents[1]
jdk=pathlib.Path(os.environ['JAVA_HOME']) if os.environ.get('JAVA_HOME') else next((root/'.runtime/jdk').glob('*/Contents/Home'))
out=root/'build/tests'
out.mkdir(parents=True,exist_ok=True)
jar=pathlib.Path(os.environ.get('JSON_JAR',str(root/'.runtime/json.jar') if (root/'.runtime/json.jar').is_file() else '/tmp/tcl-tv-tools/json.jar'))
sources=[root/'app/src/cn/family/cinema'/name for name in ['Quota.java','PlaybackAccess.java','FamilySchedule.java','FamilyLists.java','FamilyArchive.java','BackupExchange.java','LibraryAudit.java','DuplicateLinks.java','OfflineCopies.java','LocalFiles.java','LibraryPath.java','HttpSafety.java','PosterLimits.java','SeriesCover.java','ProgrammeMetadata.java','SeriesDiscovery.java','SolarTheme.java','State.java','MacLibrary.java','LanDiscovery.java','SeriesCatalog.java','StoryNumbers.java','VirtualEpisodes.java','ChapterReader.java','PhoneTransfers.java','WatchLog.java','PlaybackBookmarks.java','BootSession.java','BackupArchive.java','NetworkRecoveryPolicy.java']]+sorted(p for p in (root/'tests').rglob('*.java') if 'tv-ui' not in p.parts and 'share-ui' not in p.parts)
subprocess.run([str(jdk/'bin/javac'),'-encoding','UTF-8','-cp',str(jar),'-d',str(out),*map(str,sources)],check=True)
for test in ['PlaybackAccessTest','SeriesDiscoveryTest','SeriesCoverTest','DuplicateLinksTest','FamilyRecoveryTest','FamilyPlanningTest','PhoneTransfersTest','VirtualEpisodesTest','BookmarksTest','FamilyRestTest','LocalFilesTest','FamilyFeaturesTest','LibraryPathTest','ParentGrantTest','PlaylistCapacityTest','SecurityRegressionTest','QuotaTest','SolarThemeTest','StateTest','ClockRecoveryTest','SeriesAndHistoryTest','GentleEpisodeTest','BootSessionTest','BackupArchiveTest','ResumePlaybackTest','SeasonGroupingTest','NetworkRecoveryPolicyTest']:
    subprocess.run([str(jdk/'bin/java'),'-cp',str(out)+os.pathsep+str(jar),'cn.family.cinema.'+test],check=True)
html=(root/'app/assets/admin.html').read_text()
script=out/'admin.js'
script.write_text(re.search(r'<script>([\s\S]*)</script>',html).group(1))
subprocess.run(['node','--check',str(script)],check=True)
print('Admin JavaScript syntax passed')
