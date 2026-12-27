#!/usr/bin/env python3
import os
import importlib.util
import pathlib
import subprocess
import tempfile
import threading
import sys

root=pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0,str(root/'mac_library'))
spec=importlib.util.spec_from_file_location('mac_source',root/'mac_library/server.py')
module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module)
jdk=pathlib.Path(os.environ['JAVA_HOME']) if os.environ.get('JAVA_HOME') else next((root/'.runtime/jdk').glob('*/Contents/Home'))
with tempfile.TemporaryDirectory() as temporary:
    folder=pathlib.Path(temporary)/'TV-movie';(folder/'动画片').mkdir(parents=True)
    for name in ['第 1 集.mp4','第 2 集.mp4']:(folder/'动画片'/name).write_bytes(b'0123456789')
    library=module.Library(folder,pathlib.Path(temporary)/'config.json')
    from catalog import Catalog
    library.catalog_index=Catalog(library)
    for i,path in enumerate(sorted(folder.rglob('*.mp4'))):
        info=path.stat();library.catalog_index.cache[str(path.relative_to(folder))]={'stamp':[info.st_mtime_ns,info.st_size],'durationMs':(i+1)*60000,'checked':0}
    (folder/'其他节目').mkdir()
    optional=[]
    if '--chapters' in sys.argv:
        sys.path.insert(0,str(root/'tests'))
        from test_episodes import fixture
        movie=fixture(folder/'其他节目')
        info=movie.stat()
        library.catalog_index.cache[str(movie.relative_to(folder))]={'stamp':[info.st_mtime_ns,info.st_size],'durationMs':9000,'checked':0}
        optional.append('--chapters')
    else:
        (folder/'其他节目'/'未选入.mp4').write_bytes(b'not approved')
    # Sign an old synthetic path, then move only the temporary fixture to mirror a renamed episode.
    import json
    pair=folder/'搬家测试';pair.mkdir()
    old=pair/'第 1 集【旧】.mp4';old.write_bytes(b'fixture')
    previous=library.resolve([str(old.relative_to(folder))])['items'][0]
    new=pair/'第 1 集.mp4';old.rename(new)
    info=new.stat()
    library.catalog_index.cache[str(new.relative_to(folder))]={'stamp':[info.st_mtime_ns,info.st_size],'durationMs':60000,'checked':0}
    old_info=pathlib.Path(temporary)/'missing.json';old_info.write_text(json.dumps(previous))
    code=library.config['pairCode']
    server=module.MediaServer((module.lan_address(),0),library)
    worker=threading.Thread(target=server.serve_forever,daemon=True);worker.start()
    try:
        subprocess.run([str(jdk/'bin/java'),'-cp',str(root/'build/tests')+os.pathsep+os.environ.get('JSON_JAR',str(root/'.runtime/json.jar') if (root/'.runtime/json.jar').is_file() else '/tmp/tcl-tv-tools/json.jar'),
                        'cn.family.cinema.MacIntegrationTest',f'http://{server.server_address[0]}:{server.server_port}',code,*optional,str(old_info)],check=True)
    finally:
        server.shutdown();server.server_close();worker.join()
