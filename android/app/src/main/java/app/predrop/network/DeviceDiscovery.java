package app.predrop.network;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Set;

/** Resilient LAN discovery. Discovery metadata is never treated as authentication. */
public final class DeviceDiscovery {
    public static final String SERVICE_TYPE = "_predrop._tcp.";
    public interface Listener {
        void onDevicesChanged(List<Peer> peers);
        void onError(String message);
    }
    public static final class Peer {
        public final String name, host, deviceId;
        public final int port;
        private final String serviceName;
        Peer(String name, String host, int port, String deviceId, String serviceName) {
            this.name=name; this.host=host; this.port=port; this.deviceId=deviceId; this.serviceName=serviceName;
        }
    }
    private final Context context;
    private final NsdManager nsd;
    private final String localDeviceId;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Peer> peers = new ArrayList<>();
    private final Set<String> resolving = new HashSet<>();
    private final Map<String, Integer> resolveFailures = new HashMap<>();
    private NsdManager.DiscoveryListener discovery;
    private WifiManager.MulticastLock multicastLock;
    private boolean running;
    private Listener activeListener;

    public DeviceDiscovery(Context context) {
        this.context=context.getApplicationContext();
        this.localDeviceId=new app.predrop.security.InstallationIdentityStore(this.context).getOrCreateId();
        nsd=(NsdManager)this.context.getSystemService(Context.NSD_SERVICE);
    }

    public synchronized void start(Listener listener) {
        if (listener==null) throw new IllegalArgumentException("Discovery listener is required.");
        if (running) { activeListener=listener; publish(listener); return; }
        if (nsd==null) { notifyError(listener,"Android nearby-device discovery is unavailable."); return; }
        activeListener=listener; running=true; peers.clear(); resolving.clear(); resolveFailures.clear();
        WifiManager wifi=(WifiManager)context.getSystemService(Context.WIFI_SERVICE);
        if (wifi!=null) try {
            multicastLock=wifi.createMulticastLock("PredropDiscovery");
            multicastLock.setReferenceCounted(false); multicastLock.acquire();
        } catch (RuntimeException ignored) { multicastLock=null; }
        discovery=new NsdManager.DiscoveryListener() {
            @Override public void onDiscoveryStarted(String type) { }
            @Override public void onServiceFound(NsdServiceInfo service) {
                if (service==null || !SERVICE_TYPE.equals(service.getServiceType())) return;
                final String key=service.getServiceName();
                synchronized(DeviceDiscovery.this) {
                    if (!running || key==null || !resolving.add(key)) return;
                }
                try {
                    nsd.resolveService(service,new NsdManager.ResolveListener() {
                        @Override public void onResolveFailed(NsdServiceInfo info,int error) {
                            final int attempt;
                            synchronized(DeviceDiscovery.this) {
                                resolving.remove(key);
                                Integer previous=resolveFailures.get(key);
                                attempt=previous==null?1:previous+1;
                                resolveFailures.put(key,attempt);
                            }
                            // Retry transient OEM/Android NSD resolve failures a couple of times.
                            if(attempt<=2) main.postDelayed(() -> {
                                synchronized(DeviceDiscovery.this) {
                                    if(!running || !resolving.add(key)) return;
                                }
                                try { nsd.resolveService(service,this); }
                                catch(RuntimeException retryFailure) {
                                    synchronized(DeviceDiscovery.this) { resolving.remove(key); }
                                }
                            }, 500L*attempt);
                        }
                        @Override public void onServiceResolved(NsdServiceInfo info) {
                            synchronized(DeviceDiscovery.this) {
                                resolving.remove(key);
                                resolveFailures.remove(key);
                                if (!running || info==null || info.getHost()==null || info.getPort()<=0) return;
                                byte[] rawId=info.getAttributes().get("deviceId");
                                if (rawId==null) return;
                                String id=new String(rawId,java.nio.charset.StandardCharsets.UTF_8);
                                if (!id.matches("[A-Za-z0-9._:-]{1,128}") || localDeviceId.equals(id)) return;
                                byte[] rawName=info.getAttributes().get("deviceName");
                                String name=rawName==null?info.getServiceName():
                                    new String(rawName,java.nio.charset.StandardCharsets.UTF_8);
                                Peer peer=new Peer(safeName(name),info.getHost().getHostAddress(),
                                    info.getPort(),id,info.getServiceName());
                                boolean replaced=false;
                                for(int i=0;i<peers.size();i++) if(peers.get(i).deviceId.equals(id)) {
                                    peers.set(i,peer); replaced=true; break;
                                }
                                if(!replaced && peers.size()<64) peers.add(peer);
                                publish(activeListener);
                            }
                        }
                    });
                } catch(RuntimeException e) {
                    synchronized(DeviceDiscovery.this) { resolving.remove(key); }
                }
            }
            @Override public void onServiceLost(NsdServiceInfo service) {
                synchronized(DeviceDiscovery.this) {
                    if(!running || service==null) return;
                    resolving.remove(service.getServiceName());
                    resolveFailures.remove(service.getServiceName());
                    for(int i=peers.size()-1;i>=0;i--)
                        if(peers.get(i).serviceName.equals(service.getServiceName())) peers.remove(i);
                    publish(activeListener);
                }
            }
            @Override public void onStartDiscoveryFailed(String type,int error) {
                Listener callback;
                synchronized(DeviceDiscovery.this) {
                    callback=activeListener; running=false; discovery=null; resolving.clear(); resolveFailures.clear(); releaseLock();
                }
                if(callback!=null) notifyError(callback,
                    "Nearby search could not start (Android error "+error+"). Tap Find nearby to retry.");
            }
            @Override public void onStopDiscoveryFailed(String type,int error) {
                Listener callback; synchronized(DeviceDiscovery.this){callback=activeListener;}
                if(callback!=null) notifyError(callback,"Nearby search could not stop cleanly. Try again.");
            }
            @Override public void onDiscoveryStopped(String type) { }
        };
        try { nsd.discoverServices(SERVICE_TYPE,NsdManager.PROTOCOL_DNS_SD,discovery); }
        catch(RuntimeException e) {
            running=false; discovery=null; releaseLock();
            notifyError(listener,"Nearby search failed. Check Wi-Fi/local-network access and retry.");
        }
    }

    private void releaseLock() {
        if(multicastLock!=null) {
            try { if(multicastLock.isHeld()) multicastLock.release(); } catch(RuntimeException ignored) { }
            multicastLock=null;
        }
    }
    public synchronized void stop() {
        activeListener=null;
        if(running && nsd!=null && discovery!=null)
            try { nsd.stopServiceDiscovery(discovery); } catch(RuntimeException ignored) { }
        running=false; discovery=null; resolving.clear(); releaseLock();
    }
    public synchronized List<Peer> snapshot() {
        return Collections.unmodifiableList(new ArrayList<>(peers));
    }
    private static String safeName(String value) {
        if(value==null) return "Predrop device";
        String clean=value.replaceAll("[\\p{Cntrl}]","").trim();
        if(clean.isEmpty()) return "Predrop device";
        return clean.length()>40?clean.substring(0,40):clean;
    }
    private void publish(Listener listener) {
        if(listener==null) return;
        List<Peer> copy=snapshot();
        main.post(() -> listener.onDevicesChanged(copy));
    }
    private void notifyError(Listener listener,String message) { main.post(() -> listener.onError(message)); }
}