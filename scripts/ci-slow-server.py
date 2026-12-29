"""CI only: serve one of our own videos slowly, so a download can be seen running."""
import http.server, os, sys, time
F = sys.argv[1]
class H(http.server.BaseHTTPRequestHandler):
    def head(self):
        self.send_response(200); self.send_header("Content-Type", "video/mp4")
        self.send_header("Content-Length", str(os.path.getsize(F))); self.end_headers()
    def do_HEAD(self): self.head()
    def do_GET(self):
        self.head()
        with open(F, "rb") as f:
            while b := f.read(60_000):
                self.wfile.write(b); time.sleep(.25)
http.server.ThreadingHTTPServer(("0.0.0.0", 8088), H).serve_forever()
