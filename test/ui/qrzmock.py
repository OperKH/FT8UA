#!/usr/bin/env python3
"""Мок QRZ.com для тестів 2.0: XML-вхід і логбук (STATUS, FETCH, INSERT). Порт — argv[1]."""
import sys, urllib.parse, json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

BOOK = [  # що вже є в логбуці QRZ
    "<call:5>SP9XX <qso_date:8>20261101 <time_on:4>1200 <band:3>20m <mode:3>FT8 <app_qrzlog_status:1>C <app_qrzlog_logid:3>101 <eor>",
    "<call:5>DL1AA <qso_date:8>20261102 <time_on:4>1300 <band:3>40m <mode:3>FT8 <app_qrzlog_status:1>N <app_qrzlog_logid:3>102 <eor>",
]
LOG = []

class H(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def send(self, s, ct="text/plain"):
        b = s.encode(); self.send_response(200); self.send_header("Content-Type", ct); self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b)
    def do_GET(self):
        if self.path.startswith("/xml"):
            q = self.path.split("?", 1)[1] if "?" in self.path else ""
            kv = dict(x.split("=", 1) for x in q.split(";") if "=" in x)
            u = urllib.parse.unquote(kv.get("username", "")); p = urllib.parse.unquote(kv.get("password", ""))
            LOG.append({"xml": u or kv.get("callsign", "")})
            if "callsign" in kv:
                c = urllib.parse.unquote(kv["callsign"]).upper()
                if kv.get("s") != "abc123":
                    return self.send("<QRZDatabase><Session><Error>Session Timeout</Error></Session></QRZDatabase>")
                mail = {"HA5XX": "ha5xx@example.com", "OK1AB": "ok1ab@example.com"}.get(c, "")
                return self.send("<QRZDatabase><Callsign><call>%s</call><fname>JOHN</fname>%s</Callsign><Session><Key>abc123</Key></Session></QRZDatabase>" % (c, "<email>%s</email>" % mail if mail else ""))
            if u == "UT3UTX" and p == "goodpass":
                self.send("<QRZDatabase><Session><Key>abc123</Key><SubExp>Fri Nov 5 19:43:31 2027</SubExp></Session></QRZDatabase>")
            else:
                self.send("<QRZDatabase><Session><Error>Username/password incorrect</Error></Session></QRZDatabase>")
        elif self.path == "/log":
            self.send(json.dumps(LOG), "application/json")
        else:
            self.send("?")
    def do_POST(self):
        n = int(self.headers.get("Content-Length", "0")); body = self.rfile.read(n).decode()
        f = dict(urllib.parse.parse_qsl(body))
        a = f.get("ACTION"); LOG.append({"action": a, "adif": f.get("ADIF", "")[:200], "opt": f.get("OPTION", "")})
        if f.get("KEY") != "GOODKEY":
            return self.send("RESULT=AUTH&REASON=invalid api key")
        if a == "STATUS":
            return self.send("RESULT=OK&CALLSIGN=UT3UTX&COUNT=%d" % len(BOOK))
        if a == "INSERT":
            BOOK.append(f.get("ADIF", "") .replace("<eor>", "<app_qrzlog_logid:3>%d <eor>" % (103 + len(BOOK))))
            return self.send("RESULT=OK&LOGID=%d" % (100 + len(BOOK)))
        if a == "FETCH":
            opt = f.get("OPTION", "")
            after = 0
            for p in opt.split(","):
                if p.startswith("AFTERLOGID:"): after = int(p[11:])
            if after > 0: return self.send("RESULT=FAIL&REASON=no log entries found&COUNT=0")
            adif = "".join(BOOK)
            return self.send("RESULT=OK&COUNT=%d&ADIF=%s" % (len(BOOK), adif.replace("<", "&lt;").replace(">", "&gt;")))
        self.send("RESULT=FAIL&REASON=bad action")

ThreadingHTTPServer(("127.0.0.1", int(sys.argv[1])), H).serve_forever()
