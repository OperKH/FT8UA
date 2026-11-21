import ua.ft8ua.core.web.Http;
import ua.ft8ua.core.web.RelayClient;
import ua.ft8ua.core.web.RemoteGate;
import ua.ft8ua.relay.Registry;
import ua.ft8ua.relay.RelayServer;

import java.io.File;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;

/**
 * К1 (20.11): стенд для test/ui/relay_iso.js — ретранслятор на loopback + станція-жертва (UT1VIC, справжній RemoteGate)
 * + станція-зловмисник, чия сторінка зі скриптом на тому ж домені пробує дістати сесію жертви.
 * Друкує «PORT n» і працює, доки не закриють stdin.
 */
public class RelayIsoHarness {
    static String rogueHtml() {
        return "<!doctype html><meta charset=utf-8><pre id=o>…</pre><script>"
            + "(async()=>{let r=[];"
            + "for(const u of ['/d/victimdev01/api/state','/d/victimdev01/s/'+'x'.repeat(32)+'/api/state']){"
            + " try{let x=await fetch(u,{credentials:'include'});r.push(x.status+':'+(await x.text()).slice(0,40))}catch(e){r.push('ERR')}}"
            + "try{let x=await fetch('/d/victimdev01/api/cmd?c=rx',{method:'POST',credentials:'include'});r.push('POST'+x.status)}catch(e){r.push('POSTERR')}"
            + "document.getElementById('o').textContent='DONE '+r.join(' | ')})()</script>";
    }

    public static void main(String[] a) throws Exception {
        File dir = Files.createTempDirectory("relayiso").toFile();
        RelayServer relay = new RelayServer(0, new Registry(new File(dir, "devices.txt")));
        relay.start();
        String ws = "ws://127.0.0.1:" + relay.port() + "/relay";
        final Map<String, String> store = new HashMap<String, String>();
        Http.Handler victimApp = new Http.Handler() {
            public Http.Response handle(Http.Request r) {
                if (r.path.equals("/")) {
                    Http.Response p = Http.Response.text(200, "<!doctype html><meta charset=utf-8><pre id=o>…</pre><script>"
                        + "fetch('api/state').then(x=>x.text()).then(t=>document.getElementById('o').textContent='OWN '+t)</script>");
                    p.type = "text/html; charset=utf-8";
                    return p;
                }
                if (r.path.equals("/api/state")) return Http.Response.json("{\"secret\":\"VICTIM-STATE-42\"}");
                if (r.path.equals("/api/cmd")) return Http.Response.json("{\"did\":\"" + r.param("c", "") + "\"}");
                return Http.Response.text(404, "nf");
            }
        };
        RemoteGate g = new RemoteGate(victimApp, new RemoteGate.Store() {
            public String get(String k) { return store.get(k); }
            public void put(String k, String v) { store.put(k, v); }
        }, null);
        g.setEnabled(true);
        g.setPin("victim-pass-4321");
        RelayClient victim = new RelayClient(ws, "victimdev01", "token-victim-0123456789", "UT1VIC", "2.0", g, null);
        victim.start();
        Http.Handler rogueApp = new Http.Handler() {
            public Http.Response handle(Http.Request r) {
                Http.Response p = Http.Response.text(200, rogueHtml());
                p.type = "text/html; charset=utf-8";
                return p;
            }
        };
        final Map<String, String> rs = new HashMap<String, String>(); // зловмисник має власну станцію й власний пароль; жертві дає посилання на свою сторінку
        RemoteGate rogueGate = new RemoteGate(rogueApp, new RemoteGate.Store() { public String get(String k) { return rs.get(k); } public void put(String k, String v) { rs.put(k, v); } }, null);
        rogueGate.setEnabled(true);
        rogueGate.setPin("rogue-pass-9999");
        RelayClient rogue = new RelayClient(ws, "roguedev999", "token-rogue-0123456789", "UT9ROG", "2.0", rogueGate, null);
        rogue.start();
        for (int i = 0; i < 100 && !(relay.online("victimdev01") && relay.online("roguedev999")); i++) Thread.sleep(100);
        System.out.println("PORT " + relay.port());
        System.out.flush();
        while (System.in.read() >= 0) { }
        victim.stop(); rogue.stop(); relay.stop();
        System.exit(0);
    }
}
