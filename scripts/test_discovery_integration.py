from pathlib import Path
import os, socket, subprocess, sys, time
root=Path(__file__).resolve().parents[1];sys.path.insert(0,str(root/'mac_library'))
from discovery import Discovery
from server import lan_address
address=lan_address();d=Discovery('a'*64,8766,port=0);d.start()
try:
    for _ in range(100):
        if d.socket and d.socket.getsockname()[1]:break
        time.sleep(.01)
    port=d.socket.getsockname()[1]
    jdk=Path(os.environ['JAVA_HOME']) if os.environ.get('JAVA_HOME') else next((root/'.runtime/jdk').glob('*/Contents/Home'))
    subprocess.run([str(jdk/'bin/java'),'-cp',str(root/'build/tests')+os.pathsep+os.environ.get('JSON_JAR',str(root/'.runtime/json.jar') if (root/'.runtime/json.jar').is_file() else '/tmp/tcl-tv-tools/json.jar'),
        'cn.family.cinema.LanDiscoveryIntegrationTest',address,str(port)],check=True)
    for _ in range(100):
        if d.tv_location():break
        time.sleep(.01)
    assert d.tv_location()=='http://'+address+':8765/'
    print('Mac learned authenticated TV return address; no secrets in discovery packets')
finally:d.close()
