"""Read-only media handles, including Windows junction/ADS and rename protection."""
import contextlib, os, re, threading
from pathlib import Path

_guards = {}
_lock = threading.Lock()

def valid_windows_parts(parts):
    for part in parts:
        if (any(c in part for c in ':<>"|?*\\') or part.endswith((' ', '.')) or
            any(ord(c) < 32 for c in part) or
            re.fullmatch(r'(?i)(CON|PRN|AUX|NUL|COM[0-9¹²³]|LPT[0-9¹²³])(?:\..*)?', part)):
            raise ValueError('不支持的 Windows 文件名')

def _api():
    import ctypes
    from ctypes import wintypes as w
    k = ctypes.WinDLL('kernel32', use_last_error=True)
    k.CreateFileW.argtypes = [w.LPCWSTR,w.DWORD,w.DWORD,w.LPVOID,w.DWORD,w.DWORD,w.HANDLE]
    k.CreateFileW.restype = w.HANDLE
    k.CloseHandle.argtypes = [w.HANDLE]; k.CloseHandle.restype = w.BOOL
    k.GetFinalPathNameByHandleW.argtypes = [w.HANDLE,w.LPWSTR,w.DWORD,w.DWORD]
    k.GetFinalPathNameByHandleW.restype = w.DWORD
    class Info(ctypes.Structure):
        _fields_=[('attrs',w.DWORD),('created',w.FILETIME),('accessed',w.FILETIME),('written',w.FILETIME),
                  ('volume',w.DWORD),('sizeHigh',w.DWORD),('sizeLow',w.DWORD),('links',w.DWORD),('indexHigh',w.DWORD),('indexLow',w.DWORD)]
    k.GetFileInformationByHandle.argtypes=[w.HANDLE,ctypes.POINTER(Info)]
    k.GetFileInformationByHandle.restype=w.BOOL
    return ctypes,k,Info

def handle_path(fd):
    import msvcrt
    c,k,_ = _api(); buf=c.create_unicode_buffer(32768)
    size=k.GetFinalPathNameByHandleW(msvcrt.get_osfhandle(fd),buf,len(buf),0)
    if not size or size>=len(buf):raise OSError('无法定位已打开的影片')
    return buf.value

def open_windows(root, parts, directory):
    import msvcrt
    valid_windows_parts(parts)
    c,k,Info = _api(); handles=[]
    try:
        current=Path(root)
        # Retain every parent without FILE_SHARE_DELETE, preventing junction/rename
        # swaps until the consumer closes the final media descriptor.
        for i in range(len(parts)+1):
            if i:current=current/parts[i-1]
            expected_dir = i < len(parts) or directory
            h=k.CreateFileW(str(current),0x80000000,3,None,3,0x02200000,None)
            if h==c.c_void_p(-1).value:raise c.WinError(c.get_last_error())
            handles.append(h);info=Info()
            if not k.GetFileInformationByHandle(h,c.byref(info)):raise c.WinError(c.get_last_error())
            if info.attrs & 0x400:raise ValueError('片库不读取链接、目录联接或云端占位文件')
            if bool(info.attrs & 0x10)!=expected_dir:raise ValueError('影片路径类型不匹配')
        fd=msvcrt.open_osfhandle(handles[-1],os.O_RDONLY|os.O_BINARY)
        handles.pop()
        with _lock:_guards[fd]=(handles,str(current))
        return fd
    except Exception:
        for h in reversed(handles):k.CloseHandle(h)
        raise

def close(fd):
    with _lock:guard=_guards.pop(fd,None)
    try:os.close(fd)
    finally:
        if guard:
            _,k,_=_api()
            for h in reversed(guard[0]):k.CloseHandle(h)

@contextlib.contextmanager
def file_object(fd):
    # closefd=False ensures Windows parent guards are also released.
    try:
        with os.fdopen(fd,'rb',closefd=False) as f:yield f
    finally:close(fd)

def scandir(fd):
    if os.name!='nt':return os.scandir(fd)
    with _lock:guard=_guards.get(fd)
    if guard is None:raise ValueError('目录未经过安全打开')
    return os.scandir(guard[1])

def media_input(fd):
    """Windows FFmpeg uses the pinned file path; POSIX inherits only this fd."""
    if os.name=='nt':return handle_path(fd),{'creationflags':0x08000000}
    return '/dev/fd/'+str(fd),{'pass_fds':(fd,)}
