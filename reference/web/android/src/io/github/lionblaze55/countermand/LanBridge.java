package io.github.lionblaze55.countermand;

import android.app.Activity;
import android.content.Context;
import android.net.wifi.WifiManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Local network play for the page, as window.CMNative: hosting a game, announcing it on the network, and finding
 * games others announce. Events go back through window.__cm(event, a, b). See src/net.js for the other side.
 */
public class LanBridge {
    private static final int FIND = 47801; // games announce themselves here (UDP)
    private final Activity app;
    private final WebView web;
    private volatile GameServer server;
    private volatile String info = "{}";
    private volatile DatagramSocket finder;
    private WifiManager.MulticastLock lock;

    LanBridge(Activity app, WebView web) { this.app = app; this.web = web; }

    void tell(String ev, String a, String b) {
        String js = "window.__cm&&window.__cm(" + JSONObject.quote(ev) + "," + (a == null ? "null" : JSONObject.quote(a)) + "," + (b == null ? "null" : JSONObject.quote(b)) + ")";
        app.runOnUiThread(() -> { try { web.evaluateJavascript(js, null); } catch (Exception ignored) { } });
    }

    @JavascriptInterface
    public synchronized void host(int port, String name) {
        stopHost();
        GameServer s = new GameServer(app.getAssets(), this);
        try { s.start(port); } catch (Exception e) { tell("error", "Could not open the network port. Is another game already hosting?", null); return; }
        server = s;
        try { info = new JSONObject().put("cm", 1).put("n", name).toString(); tell("hosting", new JSONObject().put("ips", new JSONArray(addresses())).toString(), null); } catch (Exception ignored) { }
        new Thread(() -> announceLoop(s), "announce").start();
    }

    @JavascriptInterface
    public void announce(String json) { try { info = new JSONObject(json).put("cm", 1).toString(); } catch (Exception ignored) { } }
    @JavascriptInterface
    public void send(String id, String text) { GameServer s = server; if (s != null) s.send(id, text); }
    @JavascriptInterface
    public void drop(String id) { GameServer s = server; if (s != null) s.drop(id); }
    @JavascriptInterface
    public synchronized void stopHost() { GameServer s = server; server = null; if (s != null) s.stop(); }
    /** Exporting a save: the system's own file picker asks where it goes. */
    @JavascriptInterface
    public void saveText(String name, String text) { app.runOnUiThread(() -> { if (app instanceof MainActivity) ((MainActivity) app).saveText(name, text); }); }

    @JavascriptInterface
    public void quit() { app.runOnUiThread(app::finishAndRemoveTask); }

    @JavascriptInterface
    public synchronized void scan(boolean on) {
        DatagramSocket old = finder;
        finder = null;
        if (old != null) old.close();
        if (lock != null && lock.isHeld()) lock.release();
        if (!on) return;
        WifiManager wm = (WifiManager) app.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm != null) { lock = wm.createMulticastLock("countermand"); lock.setReferenceCounted(false); lock.acquire(); }
        new Thread(() -> {
            try (DatagramSocket s = new DatagramSocket(null)) {
                s.setReuseAddress(true);
                s.bind(new InetSocketAddress(FIND));
                finder = s;
                byte[] buf = new byte[2048];
                while (finder == s) {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    s.receive(p);
                    String t = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
                    try { if (new JSONObject(t).has("cm")) tell("lan", t, p.getAddress().getHostAddress()); } catch (Exception ignored) { }
                }
            } catch (Exception ignored) { /* closed, or no network */ }
        }, "scan").start();
    }

    void stopAll() { stopHost(); scan(false); }

    private void announceLoop(GameServer s) {
        try (DatagramSocket out = new DatagramSocket()) {
            out.setBroadcast(true);
            while (server == s || server == null && s.running()) {
                byte[] b = info.getBytes(StandardCharsets.UTF_8);
                for (InetAddress a : broadcasts()) try { out.send(new DatagramPacket(b, b.length, a, FIND)); } catch (Exception ignored) { }
                Thread.sleep(1500);
            }
        } catch (Exception ignored) { /* no network: people can still type the address */ }
    }

    private static List<InterfaceAddress> local() {
        List<InterfaceAddress> l = new ArrayList<>();
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback() || n.getName().startsWith("rmnet") || n.getName().startsWith("ccmni")) continue; // skip mobile data
                for (InterfaceAddress a : n.getInterfaceAddresses()) if (a.getAddress() instanceof Inet4Address) l.add(a);
            }
        } catch (Exception ignored) { }
        return l;
    }
    private static List<String> addresses() { List<String> l = new ArrayList<>(); for (InterfaceAddress a : local()) l.add(a.getAddress().getHostAddress()); return l; }
    private static List<InetAddress> broadcasts() throws Exception {
        List<InetAddress> l = new ArrayList<>();
        for (InterfaceAddress a : local()) if (a.getBroadcast() != null) l.add(a.getBroadcast());
        if (l.isEmpty()) l.add(InetAddress.getByName("255.255.255.255"));
        return l;
    }
}
