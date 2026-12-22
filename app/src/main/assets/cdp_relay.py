# Jembatan AutoHub <-> Chrome lewat --remote-debugging-pipe (tanpa port jaringan, hanya AutoHub yang bisa mengendalikan).
# stdin : perintah JSON (satu per baris) -> Chrome
# stdout: balasan/peristiwa JSON dari Chrome (satu per baris)
import os, sys, subprocess, threading
args = sys.argv[1:]
r1, w1 = os.pipe()   # AutoHub -> Chrome (Chrome membaca fd 3)
r2, w2 = os.pipe()   # Chrome -> AutoHub (Chrome menulis fd 4)
os.dup2(r1, 20); os.dup2(w2, 21)
def pre():
    os.dup2(20, 3); os.dup2(21, 4)
p = subprocess.Popen(['/opt/google/chrome/chrome'] + args[:-1] + ['--remote-debugging-pipe', args[-1]],
                     preexec_fn=pre, close_fds=False, stdin=subprocess.DEVNULL, stdout=sys.stderr)
os.close(r1); os.close(w2); os.close(20); os.close(21)
out = sys.stdout.buffer
def from_chrome():
    buf = b''
    while True:
        d = os.read(r2, 1 << 16)
        if not d: break
        buf += d
        while b'\0' in buf:
            m, buf = buf.split(b'\0', 1)
            out.write(m.replace(b'\n', b' ') + b'\n'); out.flush()
    os._exit(0)
threading.Thread(target=from_chrome, daemon=True).start()
print('CDP SIAP', file=sys.stderr, flush=True)
for line in sys.stdin.buffer:
    line = line.strip()
    if line:
        os.write(w1, line + b'\0')
p.wait()
