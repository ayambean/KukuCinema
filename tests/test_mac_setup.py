import json
import plistlib
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch
sys.path.insert(0, str(Path(__file__).resolve().parents[1]/'mac_library'))
import manage
from server import Library


class MacSetupTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.base = Path(self.temp.name)
        self.root = self.base/'movies'; self.root.mkdir()
        self.config = self.base/'keys/config.json'
        self.plist = self.base/'agents/library.plist'
        self.patches = [patch.object(manage, 'CONFIG', self.config), patch.object(manage, 'PLIST', self.plist),
                        patch.object(manage, 'PROJECT', self.base), patch.object(manage, 'lan_address', return_value='192.168.1.2')]
        for p in self.patches:p.start()

    def tearDown(self):
        for p in reversed(self.patches):p.stop()
        self.temp.cleanup()

    def test_configure_persists_selected_root_and_credentials(self):
        lib = Library(self.root,self.config); token = lib.config['access']
        with patch.object(sys, 'argv', ['manage.py','configure','--root',str(self.root)]), patch.object(manage.subprocess, 'run'):
            manage.main()
        self.assertEqual(manage.configured_root(), self.root.resolve())
        argv=plistlib.loads(self.plist.read_bytes())['ProgramArguments']
        self.assertEqual(argv[argv.index('--root')+1],str(self.root.resolve()))
        self.assertEqual(json.loads(self.config.read_text())['access'],token)
        self.assertEqual(self.plist.stat().st_mode & 0o777, 0o600)

    def test_failed_restart_restores_previous_folder_and_signatures(self):
        Library(self.root,self.config)
        old_config=self.config.read_bytes()
        self.plist.parent.mkdir()
        old_plist=plistlib.dumps({'ProgramArguments':['python',str(self.base/'mac_library/server.py'),'--root',str(self.root)]})
        self.plist.write_bytes(old_plist)
        new=self.base/'other';new.mkdir()
        def run(args,**kwargs):
            if args[1]=='bootstrap' and kwargs.get('check'):
                raise subprocess.CalledProcessError(1,args)
            return subprocess.CompletedProcess(args,0)
        with patch.object(sys,'argv',['manage.py','configure','--root',str(new)]),patch.object(manage.subprocess,'run',side_effect=run):
            with self.assertRaises(subprocess.CalledProcessError):manage.main()
        self.assertEqual(self.config.read_bytes(),old_config)
        self.assertEqual(self.plist.read_bytes(),old_plist)

    def test_stopping_does_not_require_missing_drive(self):
        self.config.parent.mkdir()
        self.config.write_text(json.dumps({'movieRoot':str(self.base/'unplugged')}))
        with patch.object(sys,'argv',['manage.py','stop']),patch.object(manage.subprocess,'run') as run:
            manage.main()
        self.assertEqual(run.call_args.args[0][1],'bootout')

    def test_whole_home_is_not_a_movie_share(self):
        with self.assertRaises(ValueError):manage.validate_root(Path.home())
