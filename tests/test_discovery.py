import json
from pathlib import Path
import sys
import unittest
sys.path.insert(0, str(Path(__file__).resolve().parents[1]/'mac_library'))
from discovery import Discovery, proof

class DiscoveryTest(unittest.TestCase):
    def setUp(self):
        self.token='ab'*32;self.d=Discovery(self.token,8766)
        self.nonce='12'*16;self.peer=('192.168.50.31',45000);self.mac='192.168.50.30'
    def query(self, token=None):
        return json.dumps({'type':'find','nonce':self.nonce,'proof':proof(token or self.token,'find|'+self.nonce)}).encode()
    def confirm(self,offer,token=None):
        return json.dumps({'type':'confirm','nonce':self.nonce,'proof':proof(token or self.token,'confirm|'+self.nonce+'|'+offer['challenge'])}).encode()
    def test_authenticated_bidirectional_discovery_and_expiry(self):
        offer=json.loads(self.d.handle(self.query(),self.peer,self.mac,10))
        self.assertEqual(offer['proof'],proof(self.token,f"offer|{self.nonce}|{offer['challenge']}|{self.mac}|8766"))
        self.assertIsNone(self.d.tv_location(11))
        self.d.handle(self.confirm(offer),self.peer,self.mac,11)
        self.assertEqual(self.d.tv_location(12),'http://192.168.50.31:8765/')
        self.assertIsNone(self.d.tv_location(132))
        # A consumed confirmation cannot change or refresh the remembered address.
        self.d.handle(self.confirm(offer),self.peer,self.mac,133)
        self.assertIsNone(self.d.tv_location(133))
    def test_wrong_key_malformed_and_public_requests_are_ignored(self):
        self.assertIsNone(self.d.handle(self.query('cd'*32),self.peer,self.mac))
        for value in [b'null',b'[]',b'{}',b'no json',b'x'*1025]:
            self.assertIsNone(self.d.handle(value,self.peer,self.mac))
        self.assertIsNone(self.d.handle(self.query(),('8.8.8.8',45000),self.mac))
        self.assertIsNone(self.d.handle(self.query(),self.peer,'8.8.8.8'))
    def test_confirmation_must_match_challenge_source_and_deadline(self):
        offer=json.loads(self.d.handle(self.query(),self.peer,self.mac,10))
        self.d.handle(self.confirm(offer,'cd'*32),self.peer,self.mac,11)
        self.d.handle(self.confirm(offer),('192.168.50.99',45000),self.mac,11)
        self.d.handle(self.confirm(offer),self.peer,self.mac,21)
        self.assertIsNone(self.d.tv_location(21))
    def test_duplicate_delivery_and_bounded_pending(self):
        first=self.d.handle(self.query(),self.peer,self.mac,10)
        self.assertEqual(first,self.d.handle(self.query(),self.peer,self.mac,11))
        for i in range(100):
            self.d.handle(self.query(),(self.peer[0],46000+i),self.mac,12)
        self.assertLessEqual(len(self.d.pending),64)
    def test_dhcp_address_change_updates_both_directions(self):
        offer=json.loads(self.d.handle(self.query(),self.peer,self.mac,10))
        self.d.handle(self.confirm(offer),self.peer,self.mac,11)
        peer=('192.168.50.60',45001);mac='192.168.50.70'
        offer=json.loads(self.d.handle(self.query(),peer,mac,20))
        self.assertEqual(offer['address'],mac)
        self.d.handle(self.confirm(offer),peer,mac,21)
        self.assertEqual(self.d.tv_location(22),'http://192.168.50.60:8765/')
