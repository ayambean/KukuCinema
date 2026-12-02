"""Paired, bounded LAN discovery. Never transmits the pairing credential."""
import hashlib
import hmac
import ipaddress
import json
import re
import secrets
import socket
import threading
import time

PORT = 8767
PREFIX = 'cinema-discovery-v1|'


def private_ip(value):
    try:
        ip = ipaddress.IPv4Address(value)
        return any(ip in n for n in (ipaddress.IPv4Network('10.0.0.0/8'),
                   ipaddress.IPv4Network('172.16.0.0/12'), ipaddress.IPv4Network('192.168.0.0/16')))
    except ValueError:
        return False


def proof(token, text):
    return hmac.new(token.encode('ascii'), (PREFIX + text).encode('ascii'), hashlib.sha256).hexdigest()


class Discovery:
    def __init__(self, token, http_port, port=PORT):
        self.token, self.http_port, self.port = token, http_port, port
        self.pending = {}
        self.last_tv = None
        self.lock = threading.Lock()
        self.socket = None
        self.closed = threading.Event()
        self.thread = None

    def handle(self, data, peer, address, now=None):
        now = time.monotonic() if now is None else now
        if len(data) > 1024 or not private_ip(peer[0]) or not private_ip(address):
            return None
        try:
            msg = json.loads(data)
            nonce, kind = msg['nonce'], msg['type']
            if not isinstance(nonce, str) or not re.fullmatch('[0-9a-f]{32}', nonce):
                return None
            signature = msg.get('proof', '')
            if not isinstance(signature, str) or not re.fullmatch('[0-9a-f]{64}', signature):
                return None
            with self.lock:
                self.pending = {k: v for k, v in self.pending.items() if now - v[0] < 10}
                key = (peer[0], peer[1], nonce)
                if kind == 'find' and hmac.compare_digest(signature, proof(self.token, 'find|' + nonce)):
                    if len(self.pending) >= 64:
                        return None
                    challenge = self.pending[key][1] if key in self.pending else secrets.token_hex(16)
                    self.pending[key] = (now, challenge)
                    text = f'offer|{nonce}|{challenge}|{address}|{self.http_port}'
                    return json.dumps({'type': 'offer', 'nonce': nonce, 'challenge': challenge,
                        'address': address, 'port': self.http_port, 'proof': proof(self.token, text)}).encode()
                if kind == 'confirm' and key in self.pending:
                    started, challenge = self.pending[key]
                    if hmac.compare_digest(signature, proof(self.token, f'confirm|{nonce}|{challenge}')):
                        del self.pending[key]
                        self.last_tv = (peer[0], now)
        except (ValueError, TypeError, KeyError, UnicodeError):
            pass
        return None

    def tv_location(self, now=None):
        now = time.monotonic() if now is None else now
        with self.lock:
            if self.last_tv and now - self.last_tv[1] < 120:
                return 'http://' + self.last_tv[0] + ':8765/'
        return None

    def start(self):
        self.thread = threading.Thread(target=self.run, name='cinema-discovery', daemon=True)
        self.thread.start()

    def run(self):
        while not self.closed.is_set():
            try:
                with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
                    self.socket = sock
                    sock.bind(('0.0.0.0', self.port));sock.settimeout(1)
                    while not self.closed.is_set():
                        try:
                            data, peer = sock.recvfrom(1025)
                            if not private_ip(peer[0]):
                                continue
                            with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as route:
                                route.connect(peer);address = route.getsockname()[0]
                            reply = self.handle(data, peer, address)
                            if reply is not None:
                                sock.sendto(reply, peer)
                        except socket.timeout:
                            continue
            except OSError:
                # Network/port failures must not prevent normal media streaming.
                self.closed.wait(5)
            finally:
                self.socket = None

    def close(self):
        self.closed.set()
        sock = self.socket
        if sock:
            sock.close()
        if self.thread:
            self.thread.join(timeout=2)
