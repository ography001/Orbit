package com.slipjet.game;

import android.app.Activity;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {
    private static final int TCP = 47800, UDP = 47801;
    private WebView web;
    private WifiManager.MulticastLock lock;
    private volatile int run;               // bumps on every new attempt or stop
    private volatile ServerSocket server;
    private volatile DatagramSocket udp;
    private final Map<Integer,Peer> peers = new ConcurrentHashMap<>();
    private volatile String info = "";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        lock = ((WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE)).createMulticastLock("slipjet");
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        web.addJavascriptInterface(new Lan(), "LAN");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
    }

    @Override protected void onDestroy() { stopLan(); web.destroy(); super.onDestroy(); }

    private void js(int id, String fn, String a, String b) {
        runOnUiThread(() -> {
            if (id == run) web.evaluateJavascript(fn + "(" + JSONObject.quote(a) + "," + JSONObject.quote(b) + ")", null);
        });
    }

    private synchronized void stopLan() {
        run++;
        try { if (server != null) server.close(); } catch (IOException ignored) {}
        if (udp != null) udp.close();
        for (Peer p : peers.values()) p.close();
        peers.clear();
        if (lock != null && lock.isHeld()) lock.release();
    }

    /** One connection; writes are queued so the page never waits on the network. */
    private static class Peer {
        final Socket s;
        final ExecutorService out = Executors.newSingleThreadExecutor();
        Peer(Socket s) { this.s = s; }
        void send(String line) {
            try { out.execute(() -> {
                try { s.getOutputStream().write((line + "\n").getBytes(StandardCharsets.UTF_8)); }
                catch (IOException e) { shut(); }
            }); } catch (RejectedExecutionException ignored) {}
        }
        void shut() { try { s.close(); } catch (IOException ignored) {} }
        void close() { try { out.execute(this::shut); out.shutdown(); } catch (RejectedExecutionException ignored) {} }
    }

    private void listen(int gen, int pid, Peer p) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.s.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while (gen == run && (line = r.readLine()) != null) js(gen, "onNet", String.valueOf(pid), line);
        } catch (IOException ignored) {}
        peers.remove(pid, p);
        p.close();
        js(gen, "onNetGone", String.valueOf(pid), "");
    }

    /** Raw mouse input while playing: the cursor is hidden and never stops at the screen edge. */
    private void capture(boolean on) {
        if (Build.VERSION.SDK_INT < 26) return;
        turnX = turnY = 0;
        if (!on) { web.releasePointerCapture(); return; }
        web.setFocusableInTouchMode(true);
        web.requestFocus();
        web.setOnCapturedPointerListener((v, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_MOVE) {
                float x = 0, y = 0;
                for (int i = 0; i < e.getHistorySize(); i++) {
                    x += e.getHistoricalAxisValue(MotionEvent.AXIS_RELATIVE_X, i);
                    y += e.getHistoricalAxisValue(MotionEvent.AXIS_RELATIVE_Y, i);
                }
                x += e.getAxisValue(MotionEvent.AXIS_RELATIVE_X);
                y += e.getAxisValue(MotionEvent.AXIS_RELATIVE_Y);
                turnX += x;
                turnY += y;
                turn();
            } else if (a == MotionEvent.ACTION_BUTTON_PRESS || a == MotionEvent.ACTION_BUTTON_RELEASE) {
                int b = e.getActionButton() == MotionEvent.BUTTON_PRIMARY ? 0 : 2;
                page("onNativeButton(" + b + "," + (a == MotionEvent.ACTION_BUTTON_PRESS) + ")");
            } else if (a == MotionEvent.ACTION_SCROLL) {
                page("onNativeWheel()");
            }
            return true;
        });
        web.requestPointerCapture();
    }

    private float turnX, turnY;
    private boolean turning;

    /** Only one movement is ever on its way to the page; the rest add up meanwhile, so nothing queues. */
    private void turn() {
        if (turning || (turnX == 0 && turnY == 0)) return;
        turning = true;
        String call = "window.onNativeMouse&&onNativeMouse(" + turnX + "," + turnY + ")";
        turnX = turnY = 0;
        web.evaluateJavascript(call, done -> {
            turning = false;
            turn();
        });
    }

    private void page(String call) { web.evaluateJavascript("window." + call, null); }

    @Override public void onPointerCaptureChanged(boolean on) {
        super.onPointerCaptureChanged(on);
        page("onNativeLock&&onNativeLock(" + on + ")");
    }

    class Lan {
        @JavascriptInterface public void capture(boolean on) { runOnUiThread(() -> MainActivity.this.capture(on)); }
        @JavascriptInterface public void stop() { stopLan(); }
        @JavascriptInterface public void info(String json) { info = json; }
        @JavascriptInterface public void kick(int pid) { Peer p = peers.get(pid); if (p != null) p.close(); }
        @JavascriptInterface public void send(int pid, String line) { Peer p = peers.get(pid); if (p != null) p.send(line); }

        @JavascriptInterface public void host(String json) {
            stopLan();
            info = json;
            final int gen = run;
            lock.acquire();
            new Thread(() -> {
                try (DatagramSocket d = new DatagramSocket(null)) {
                    d.setReuseAddress(true);
                    d.bind(new InetSocketAddress(UDP));
                    udp = d;
                    byte[] buf = new byte[64];
                    while (gen == run) {
                        DatagramPacket p = new DatagramPacket(buf, buf.length);
                        d.receive(p);
                        byte[] yes = ("SJ2!" + info).getBytes(StandardCharsets.UTF_8);
                        if (new String(buf, 0, p.getLength()).equals("SJ2?")) d.send(new DatagramPacket(yes, yes.length, p.getSocketAddress()));
                    }
                } catch (IOException ignored) {}
            }).start();
            new Thread(() -> {
                try (ServerSocket ss = new ServerSocket()) {
                    ss.setReuseAddress(true);
                    ss.bind(new InetSocketAddress(TCP));
                    server = ss;
                    for (int next = 1; gen == run; next++) {
                        final Socket s = ss.accept();
                        s.setTcpNoDelay(true);
                        final int pid = next;
                        final Peer p = new Peer(s);
                        peers.put(pid, p);
                        new Thread(() -> listen(gen, pid, p)).start();
                    }
                } catch (IOException e) {
                    js(gen, "onLanError", "Couldn't host. Check Wi-Fi or hotspot and try again.", "");
                }
            }).start();
        }

        @JavascriptInterface public void find() {
            stopLan();
            final int gen = run;
            lock.acquire();
            new Thread(() -> {
                try (DatagramSocket d = new DatagramSocket()) {
                    udp = d;
                    d.setBroadcast(true);
                    d.setSoTimeout(300);
                    byte[] ask = "SJ2?".getBytes(), buf = new byte[2048];
                    for (int i = 0; i < 10 && gen == run; i++) {
                        shout(d, ask, InetAddress.getByName("255.255.255.255"));
                        for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces()))
                            for (InterfaceAddress a : n.getInterfaceAddresses())
                                if (a.getBroadcast() != null) shout(d, ask, a.getBroadcast());
                        try {
                            while (gen == run) {
                                DatagramPacket p = new DatagramPacket(buf, buf.length);
                                d.receive(p);
                                String t = new String(buf, 0, p.getLength(), StandardCharsets.UTF_8);
                                if (t.startsWith("SJ2!")) js(gen, "onRoom", p.getAddress().getHostAddress(), t.substring(4));
                            }
                        } catch (SocketTimeoutException ignored) {}
                    }
                } catch (IOException ignored) {}
            }).start();
        }

        @JavascriptInterface public void connect(String ip) {
            stopLan();
            final int gen = run;
            new Thread(() -> {
                try {
                    Socket s = new Socket();
                    s.connect(new InetSocketAddress(ip, TCP), 5000);
                    s.setTcpNoDelay(true);
                    Peer p = new Peer(s);
                    peers.put(0, p);
                    js(gen, "onNetUp", "", "");
                    listen(gen, 0, p);
                } catch (IOException e) {
                    js(gen, "onLanError", "Couldn't join that room.", "");
                }
            }).start();
        }

        private void shout(DatagramSocket d, byte[] msg, InetAddress to) {
            try { d.send(new DatagramPacket(msg, msg.length, to, UDP)); } catch (IOException ignored) {}
        }
    }
}
