"""Advertise the HTTPS hostname on Windows without requiring Apple Bonjour."""
import socket, threading
from discovery import private_ip

class Announcer:
    def __init__(self,hostname,port):
        self.hostname,self.port=hostname,port
        self.closed=threading.Event()
    def start(self):
        self.thread=threading.Thread(target=self.run,name='cinema-mdns',daemon=True);self.thread.start()
    def run(self):
        from zeroconf import Zeroconf,ServiceInfo,IPVersion
        previous=();zc=None;info=None
        while not self.closed.is_set():
            try:
                from server import lan_address
                addresses=tuple(sorted({ip for ip in [lan_address(),*socket.gethostbyname_ex(socket.gethostname())[2]] if private_ip(ip)}))
                if addresses!=previous or zc is None:
                    if zc is not None:zc.close();zc=None
                    if addresses and self.hostname:
                        zc=Zeroconf(interfaces=list(addresses),ip_version=IPVersion.V4Only)
                        info=ServiceInfo('_kuku-cinema._tcp.local.',self.hostname.removesuffix('.local')+'._kuku-cinema._tcp.local.',
                            addresses=[socket.inet_aton(ip) for ip in addresses],port=self.port,server=self.hostname+'.',properties={'path':'/setup'})
                        zc.register_service(info,allow_name_change=False)
                    previous=addresses
            except Exception:
                if zc is not None:zc.close();zc=None
            self.closed.wait(20)
        if zc is not None:zc.close()
    def close(self):
        self.closed.set()
        if hasattr(self,'thread'):self.thread.join(timeout=5)
