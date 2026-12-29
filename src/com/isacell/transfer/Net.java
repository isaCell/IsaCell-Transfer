package com.isacell.transfer;

import android.content.Context;
import android.net.*;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiManager;
import android.net.wifi.p2p.WifiP2pGroup;
import android.net.wifi.p2p.WifiP2pManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.net.*;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.net.SocketFactory;

/** Conexión entre los dos teléfonos: Wi-Fi Direct o la misma red. */
@SuppressWarnings("deprecation")
final class Net {
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static WifiP2pManager p2p;
    private static WifiP2pManager.Channel channel;
    private static ConnectivityManager.NetworkCallback joined;
    private static int oldNetwork = -1;

    interface Group { void ready(String ssid, String pass); void failed(String why); }

    static List<String> addresses() {
        List<String> out = new ArrayList<>();
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                String name = n.getName();
                if (!n.isUp() || n.isLoopback() || !(name.startsWith("wlan") || name.startsWith("p2p")
                        || name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("eth"))) continue;
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address) out.add(a.getHostAddress());
            }
        } catch (SocketException e) { /* sin red */ }
        return out;
    }

    static void createGroup(final Context c, final Group g) {
        try {
            p2p = (WifiP2pManager) c.getSystemService(Context.WIFI_P2P_SERVICE);
            channel = p2p == null ? null : p2p.initialize(c, Looper.getMainLooper(), null);
            if (channel == null) { g.failed("Este teléfono no tiene Wi-Fi Direct"); return; }
            final WifiP2pManager.ActionListener start = new WifiP2pManager.ActionListener() {
                private boolean retried;
                @Override public void onSuccess() { info(g, 0); }
                @Override public void onFailure(int reason) {
                    // El primer intento puede fallar mientras el sistema libera un grupo anterior.
                    if (!retried) {
                        retried = true;
                        final WifiP2pManager.ActionListener again = this;
                        main.postDelayed(() -> { if (p2p != null) create(again, g); }, 1500);
                        return;
                    }
                    g.failed("No se pudo crear la red. Apaga el punto de acceso, apaga y enciende el Wi-Fi, "
                            + "o usa «Los dos en el mismo Wi-Fi» (código " + reason + ")");
                }
            };
            p2p.removeGroup(channel, new WifiP2pManager.ActionListener() {
                @Override public void onSuccess() { main.postDelayed(() -> create(start, g), 800); }
                @Override public void onFailure(int reason) { create(start, g); }
            });
        } catch (SecurityException e) { g.failed("Falta el permiso de ubicación o dispositivos cercanos"); }
    }

    private static void create(WifiP2pManager.ActionListener l, Group g) {
        try { p2p.createGroup(channel, l); }
        catch (SecurityException e) { g.failed("Falta el permiso de ubicación o dispositivos cercanos"); }
    }

    private static void info(final Group g, final int tries) {
        main.postDelayed(() -> {
            if (p2p == null) return;
            try {
                p2p.requestGroupInfo(channel, (WifiP2pGroup i) -> {
                    if (i != null && i.getPassphrase() != null) g.ready(i.getNetworkName(), i.getPassphrase());
                    else if (tries < 10) info(g, tries + 1);
                    else g.failed("La red no respondió");
                });
            } catch (SecurityException e) { g.failed("Falta el permiso de ubicación"); }
        }, 700);
    }

    /** Devuelve con qué fabricar el socket; en Android 10+ el sistema pide confirmar la red. */
    static SocketFactory join(Context c, String ssid, String pass) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            Class<?> type = Class.forName("android.net.wifi.WifiNetworkSpecifier$Builder");
            Object b = type.getConstructor().newInstance();
            type.getMethod("setSsid", String.class).invoke(b, ssid);
            type.getMethod("setWpa2Passphrase", String.class).invoke(b, pass);
            Object spec = type.getMethod("build").invoke(b);
            NetworkRequest.Builder req = new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
            NetworkRequest.Builder.class.getMethod("setNetworkSpecifier", Class.forName("android.net.NetworkSpecifier")).invoke(req, spec);
            final CountDownLatch wait = new CountDownLatch(1);
            final Network[] net = new Network[1];
            leave(c);
            joined = new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network n) { net[0] = n; wait.countDown(); }
                // Android 8+: se llama si la persona rechaza la red; así no se espera un minuto
                public void onUnavailable() { wait.countDown(); }
            };
            cm.requestNetwork(req.build(), joined);
            wait.await(60, TimeUnit.SECONDS);
            if (net[0] == null) throw new IOException("No se conectó a la red " + ssid);
            return net[0].getSocketFactory();
        }
        WifiManager w = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        w.setWifiEnabled(true);
        WifiConfiguration conf = new WifiConfiguration();
        conf.SSID = "\"" + ssid + "\"";
        conf.preSharedKey = "\"" + pass + "\"";
        int id = w.addNetwork(conf);
        if (id < 0) throw new IOException("Conéctate a mano en Ajustes a la red " + ssid + " (clave " + pass + ")");
        oldNetwork = id;
        w.disconnect(); w.enableNetwork(id, true); w.reconnect();
        return SocketFactory.getDefault();
    }

    /** Prueba la fábrica dada y también la red Wi-Fi: sin internet, Android mandaría todo por los datos móviles. */
    static Socket connect(Context c, SocketFactory f, List<String> ips, int port) throws Exception {
        long end = System.currentTimeMillis() + 30000;
        IOException last = new IOException("sin dirección");
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        do {
            List<SocketFactory> ways = new ArrayList<>();
            ways.add(f);
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities k = cm.getNetworkCapabilities(n);
                if (k != null && k.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) ways.add(n.getSocketFactory());
            }
            for (String ip : ips) for (SocketFactory way : ways) {
                Socket s = null;
                try {
                    s = way.createSocket();
                    s.connect(new InetSocketAddress(ip, port), 3000);
                    return s;
                } catch (IOException e) { last = e; if (s != null) s.close(); }
            }
            Thread.sleep(1000);
        } while (System.currentTimeMillis() < end);
        throw new IOException("No se encontró el teléfono nuevo. Acércalos y revisa que estén en la misma red. " + last.getMessage());
    }

    static void leave(Context c) {
        if (joined != null) {
            try { ((ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE)).unregisterNetworkCallback(joined); }
            catch (IllegalArgumentException e) { /* ya estaba */ }
            joined = null;
        }
        if (oldNetwork >= 0) {
            WifiManager w = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            w.removeNetwork(oldNetwork);
            w.reconnect();
            oldNetwork = -1;
        }
        if (p2p != null) {
            try { p2p.removeGroup(channel, null); } catch (SecurityException e) { /* sin permiso */ }
            p2p = null;
        }
    }
}
