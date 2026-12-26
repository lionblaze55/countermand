package io.github.lionblaze55.countermand;

import android.content.res.AssetManager;
import android.util.Base64;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** A small WebSocket server for the host of a local game. It also hands the game page to plain browsers. */
class GameServer {
    private static final int MAX = 4_000_000, MAX_CONNS = 16;
    private final AssetManager assets;
    private final LanBridge out;
    private final Map<String, Conn> conns = new ConcurrentHashMap<>();
    private final AtomicInteger next = new AtomicInteger(1);
    private volatile ServerSocket sock;

    GameServer(AssetManager assets, LanBridge out) { this.assets = assets; this.out = out; }

    void start(int port) throws IOException {
        ServerSocket s = new ServerSocket();
        s.setReuseAddress(true);
        s.bind(new java.net.InetSocketAddress(port));
        sock = s;
        new Thread(() -> {
            while (sock == s) try {
                Socket c = s.accept();
                if (conns.size() >= MAX_CONNS) { c.close(); continue; }
                new Thread(() -> serve(c), "player").start();
            } catch (IOException e) { break; }
        }, "server").start();
    }
    boolean running() { return sock != null; }
    void stop() {
        ServerSocket s = sock;
        sock = null;
        try { if (s != null) s.close(); } catch (IOException ignored) { }
        for (Conn c : conns.values()) c.close();
        conns.clear();
    }
    void send(String id, String text) { Conn c = conns.get(id); if (c != null) c.send(1, text.getBytes(StandardCharsets.UTF_8)); }
    void drop(String id) { Conn c = conns.get(id); if (c != null) c.close(); }

    private void serve(Socket s) {
        Conn conn = null;
        try {
            s.setTcpNoDelay(true);
            s.setSoTimeout(30_000); // players say something every 3 seconds
            DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
            String first = line(in), key = null, h;
            while (!(h = line(in)).isEmpty()) if (h.toLowerCase().startsWith("sec-websocket-key:")) key = h.substring(18).trim();
            OutputStream o = s.getOutputStream();
            if (key == null) { page(first, o); s.close(); return; }
            byte[] sha = MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII));
            o.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + Base64.encodeToString(sha, Base64.NO_WRAP) + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            o.flush();
            conn = new Conn("c" + next.getAndIncrement(), s, o);
            conns.put(conn.id, conn);
            out.tell("open", conn.id, null);
            read(in, conn);
        } catch (Exception ignored) { /* the player left or the connection broke */ }
        finally {
            try { s.close(); } catch (IOException ignored) { }
            if (conn != null) { conn.close(); if (conns.remove(conn.id) != null) out.tell("close", conn.id, null); }
        }
    }
    private void read(DataInputStream in, Conn c) throws IOException {
        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        for (;;) {
            int a = in.readUnsignedByte(), b = in.readUnsignedByte(), op = a & 15;
            long n = b & 127;
            if (n == 126) n = in.readUnsignedShort(); else if (n == 127) n = in.readLong();
            if (n < 0 || n + msg.size() > MAX || (b & 128) == 0) return;
            byte[] mask = new byte[4], d = new byte[(int) n];
            in.readFully(mask);
            in.readFully(d);
            for (int i = 0; i < d.length; i++) d[i] ^= mask[i & 3];
            if (op == 8) return;
            if (op == 9) { c.send(10, d); continue; }
            if (op == 10) continue;
            msg.write(d);
            if ((a & 128) != 0) { out.tell("text", c.id, new String(msg.toByteArray(), StandardCharsets.UTF_8)); msg.reset(); }
        }
    }
    private void page(String request, OutputStream o) throws IOException {
        String path = request.split(" ").length > 1 ? request.split(" ")[1] : "/";
        if (!path.equals("/") && !path.startsWith("/?") && !path.equals("/index.html")) { o.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII)); o.flush(); return; }
        o.write("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
        try (InputStream f = assets.open("index.html")) { byte[] b = new byte[16384]; int n; while ((n = f.read(b)) > 0) o.write(b, 0, n); }
        o.flush();
    }
    private static String line(InputStream in) throws IOException {
        StringBuilder b = new StringBuilder();
        for (int c; (c = in.read()) != '\n'; ) { if (c < 0 || b.length() > 8192) throw new IOException(); if (c != '\r') b.append((char) c); }
        return b.toString();
    }

    /** One player. Writing happens on its own thread so a slow phone can't hold up the others. */
    private static class Conn {
        final String id; private final Socket s; private final OutputStream o; private final ExecutorService w = Executors.newSingleThreadExecutor();
        Conn(String id, Socket s, OutputStream o) { this.id = id; this.s = s; this.o = o; }
        void send(int op, byte[] d) {
            try {
                w.execute(() -> {
                    try {
                        ByteArrayOutputStream f = new ByteArrayOutputStream(d.length + 10);
                        f.write(128 | op);
                        if (d.length < 126) f.write(d.length);
                        else if (d.length < 65536) { f.write(126); f.write(d.length >> 8); f.write(d.length); }
                        else { f.write(127); for (int i = 56; i >= 0; i -= 8) f.write((int) ((long) d.length >> i)); }
                        f.write(d);
                        o.write(f.toByteArray());
                        o.flush();
                    } catch (IOException e) { close(); }
                });
            } catch (Exception ignored) { /* already closed */ }
        }
        void close() { try { s.close(); } catch (IOException ignored) { } w.shutdown(); }
    }
}
