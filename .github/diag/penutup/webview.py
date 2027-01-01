#!/usr/bin/env python3
"""webview.py buka ALAMAT | js KODE: memerintah WebView AutoHub lewat tcp:9223 (protokol DevTools, tanpa pustaka tambahan)."""
import base64, json, os, socket, struct, sys, urllib.request

hal = [t for t in json.load(urllib.request.urlopen('http://127.0.0.1:9223/json', timeout=10)) if t.get('type') == 'page']
def terlihat(t):
    try: d = json.loads(t.get('description') or '{}'); return (d.get('visible', False), d.get('width', 0))
    except ValueError: return (False, 0)
if not hal: sys.exit('tidak ada halaman')
alamat = max(hal, key=terlihat)['webSocketDebuggerUrl']
s = socket.create_connection(('127.0.0.1', 9223), 10); s.settimeout(20)
s.sendall(f"GET /{alamat.split('/', 3)[3]} HTTP/1.1\r\nHost: 127.0.0.1:9223\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: {base64.b64encode(os.urandom(16)).decode()}\r\nSec-WebSocket-Version: 13\r\n\r\n".encode())
f = s.makefile('rb')
if b'101' not in f.readline(): sys.exit('ditolak')
while f.readline().strip(): pass
cara, isi = sys.argv[1], sys.argv[2]
pesan = {'id': 1, 'method': 'Page.navigate', 'params': {'url': isi}} if cara == 'buka' else \
        {'id': 1, 'method': 'Runtime.evaluate', 'params': {'expression': isi, 'userGesture': True, 'awaitPromise': True, 'returnByValue': True}}
d = json.dumps(pesan).encode(); m = os.urandom(4)
pj = bytes([0x80 | len(d)]) if len(d) < 126 else b'\xfe' + struct.pack('>H', len(d))
s.sendall(b'\x81' + pj + m + bytes(b ^ m[i % 4] for i, b in enumerate(d)))
while True:
    _, n = f.read(2); n &= 127
    if n == 126: n = struct.unpack('>H', f.read(2))[0]
    elif n == 127: n = struct.unpack('>Q', f.read(8))[0]
    j = json.loads(f.read(n))
    if j.get('id') == 1: break
r = j.get('result', {}); print(r.get('result', {}).get('value', '') if cara == 'js' else r)
if 'error' in j or r.get('errorText') or r.get('exceptionDetails'): sys.exit(json.dumps(j)[:300])
