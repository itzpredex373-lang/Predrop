package app.predrop.network;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Discovers only devices advertising the Predrop service.
 * The transfer listener is intentionally not registered until the authenticated server exists.
 */
public final class DeviceDiscovery {
    public static final String SERVICE_TYPE = "_predrop._tcp.";
    public interface Listener {
        void onDevicesChanged(List<Peer> peers);
        void onError(String message);
    }
    public static final class Peer {
        public final String name;
        public final String host;
        public final int port;
        public final String deviceId;
        private final String serviceName;
        Peer(String name, String host, int port, String deviceId, String serviceName) {
            this.name = name; this.host = host; this.port = port;
            this.deviceId = deviceId; this.serviceName = serviceName;
        }
    }

    private final Context context;
    private final NsdManager nsd;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Peer> peers = new ArrayList<>();
    private NsdManager.DiscoveryListener discovery;
    private WifiManager.MulticastLock multicastLock;
    private boolean running;

    public DeviceDiscovery(Context context) {
        this.context = context.getApplicationContext();
        nsd = (NsdManager) context.getApplicationContext().getSystemService(Context.NSD_SERVICE);
    }

    public synchronized void start(Listener listener) {
        if (listener == null) throw new IllegalArgumentException("Discovery listener is required.");
        if (running) return;
        if (nsd == null) { listener.onError("Android network service discovery is unavailable."); return; }
        running = true;
        peers.clear();
        WifiManager wifi = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wifi != null) {
            try {
                multicastLock = wifi.createMulticastLock("PredropDiscovery");
                multicastLock.setReferenceCounted(false);
                multicastLock.acquire();
            } catch (RuntimeException e) {
                multicastLock = null;
            }
        }
        discovery = new NsdManager.DiscoveryListener() {
            @Override public void onDiscoveryStarted(String type) { }
            @Override public void onServiceFound(NsdServiceInfo service) {
                if (!SERVICE_TYPE.equals(service.getServiceType())) return;
                nsd.resolveService(service, new NsdManager.ResolveListener() {
                    @Override public void onResolveFailed(NsdServiceInfo info, int error) {
                        notifyError(listener, "Could not resolve a nearby Predrop device.");
                    }
                    @Override public void onServiceResolved(NsdServiceInfo info) {
                        if (info.getHost() == null || info.getPort() <= 0) return;
                        byte[] rawId = info.getAttributes().get("deviceId");
                        if (rawId == null) return;
                        String deviceId = new String(rawId, java.nio.charset.StandardCharsets.UTF_8);
                        if (!deviceId.matches("[A-Za-z0-9._:-]{1,128}")) return;
                        String advertisedName = info.getAttributes().containsKey("deviceName")
                        ? new String(info.getAttributes().get("deviceName"), java.nio.charset.StandardCharsets.UTF_8)
                        : info.getServiceName();
                Peer peer = new Peer(safeDeviceName(advertisedName), info.getHost().getHostAddress(),
                        info.getPort(), deviceId, info.getServiceName());
                        synchronized (DeviceDiscovery.this) {
                            // Resolution callbacks can arrive after stop() or out of order.
                            if (!running) return;
                            boolean duplicate = false;
                            for (Peer p : peers) {
                                if (p.deviceId.equals(peer.deviceId) && p.host.equals(peer.host)) {
                                    duplicate = true;
                                    break;
                                }
                            }
                            if (!duplicate && peers.size() < 64) peers.add(peer);
                            publish(listener);
                        }
                    }
                });
            }
            @Override public void onServiceLost(NsdServiceInfo service) {
                synchronized (DeviceDiscovery.this) {
                    for (int i = peers.size() - 1; i >= 0; i--) if (peers.get(i).serviceName.equals(service.getServiceName())) peers.remove(i);
                    publish(listener);
                }
            }
            @Override public void onStartDiscoveryFailed(String type, int error) {
                stop(); notifyError(listener, "Predrop discovery could not start (error " + error + ").");
            }
            @Override public void onStopDiscoveryFailed(String type, int error) {
                stop(); notifyError(listener, "Predrop discovery could not stop (error " + error + ").");
            }
            @Override public void onDiscoveryStopped(String type) { }
        };
        try { nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discovery); }
        catch (RuntimeException e) { notifyError(listener, "Discovery failed: " + e.getMessage()); stop(); }
    }

    public synchronized void stop() {
        if (!running) return;
        running = false;
        if (nsd != null && discovery != null) {
            try { nsd.stopServiceDiscovery(discovery); } catch (RuntimeException ignored) { }
        }
        discovery = null;
        if (multicastLock != null) {
            try { if (multicastLock.isHeld()) multicastLock.release(); } catch (RuntimeException ignored) { }
            multicastLock = null;
        }
    }

    public synchronized List<Peer> snapshot() { return Collections.unmodifiableList(new ArrayList<>(peers)); }
    private static String safeDeviceName(String value) {
        if (value == null) return "Predrop device";
        String clean = value.replaceAll("[\\p{Cntrl}]", "").trim();
        if (clean.isEmpty()) return "Predrop device";
        return clean.length() > 40 ? clean.substring(0, 40) : clean;
    }

    private void publish(Listener listener) {
        List<Peer> copy = snapshot();
        main.post(() -> listener.onDevicesChanged(copy));
    }
    private void notifyError(Listener listener, String message) { main.post(() -> listener.onError(message)); }
}
