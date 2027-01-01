#!/usr/bin/env python3
"""Alat OBD ELM327 tiruan di TCP 35000 untuk uji-nyata.sh, menjawab seperti Geely EX5. Mencatat semua perintah."""
import socketserver, sys

JAWAB = {
    ("D01635", "224801"): "1EC6AE8005624801A7C6AAAA", ("D01635", "224802"): "1EC6AE80056248023F93AAAA",
    ("D01635", "224803"): "1EC6AE8005624803AF70AAAA", ("D01635", "22DD01"): "1EC6AE800662DD01003039AA",
    ("D01635", "22DD02"): "1EC6AE800462DD0235AAAAAA", ("D01635", "22EE06"): "1EC6AE800562EE061388AAAA",
    ("D01635", "224907"): "1EC6AE80066249070C0D02AA", ("D01635", "224908"): "1EC6AE80066249082A0CFDAA",
    ("D01650", "22EE1F"): "1ECA0E800462EE1F46AAAAAA", ("D01650", "22EE04"): "1ECA0E800462EE0488AAAAAA",
    ("D01D01", "22EFF5"): "1FA02E800462EFF5C0AAAAAA", ("D01D01", "22421B"): "1FA02E800762421B00000000",
    ("D01D01", "224218"): "1FA02E800462421800AAAAAA", ("D01A12", "224054"): "1F424E800462405402AAAAAA",
    ("D01A12", "224047"): "1F424E80056240472E00AAAA",
    ("DB33F1", "0100"): "18DAF110064100001A0000AA",
    ("DB33F1", "010D"): "18DAF11003410D00AAAAAAAA",
}

PINTU = iter(["42"] + ["62"] * 99)  # pintu pengemudi terbuka pada pembacaan kedua

class Alat(socketserver.StreamRequestHandler):
    def handle(self):
        kepala, p = "", b""
        while True:
            c = self.rfile.read(1)
            if not c: return
            if c != b"\r": p += c; continue
            s, p = p.decode("ascii", "replace"), b""
            with open(sys.argv[1], "a") as f: f.write(s + "\n")
            if s.startswith("ATSH"): kepala = s[4:]
            j = "12.6V" if s == "ATRV" else "OK" if s.startswith("AT") else JAWAB.get((kepala, s), "NO DATA")
            if (kepala, s) == ("D01D01", "2242F2"): j = "1FA02E80046242F2" + next(PINTU) + "AAAAAA"
            self.wfile.write((j + "\r\r>").encode())

class Server(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    daemon_threads = True

Server(("0.0.0.0", 35000), Alat).serve_forever()
