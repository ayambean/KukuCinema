"""GUI JSON stdin bridge: never concatenate user input into a shell command."""
import json, sys
import engine
sys.stdout.reconfigure(encoding='utf-8')
try:
    request=json.loads(sys.stdin.buffer.readline(16385))
    action=request['action']
    if action not in ['configure','status','start','stop','uninstall','pair-code','check-tv','self-test','profiles','detect-ffmpeg']:
        raise ValueError('未知操作')
    sys.argv=[sys.argv[0],action]
    for key in ['root','tv','computer','brand','system','ffmpeg']:
        if key in request:
            if not isinstance(request[key],str) or len(request[key])>4096:raise ValueError('参数无效')
            sys.argv.append('--'+key+'='+request[key])
    engine.main()
except Exception as e:
    print(json.dumps({'ok':False,'error':str(e)},ensure_ascii=False));sys.exit(1)
