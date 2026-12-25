package app.predrop.pairing;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import java.util.HashSet;
import java.util.Set;

/** Resolves a QR-identified device to its local endpoint without showing or asking for an IP. */
public final class PairingDeviceDiscovery {
    public interface Callback { void onFound(String name,String host,int port); void onFailure(String message); }
    private final Context context;
    private final NsdManager nsd;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Set<String> resolving=new HashSet<>();
    private NsdManager.DiscoveryListener listener;
    private WifiManager.MulticastLock lock;
    private boolean stopped=true;
    private Runnable timeout;
    public PairingDeviceDiscovery(Context context) {
        this.context=context.getApplicationContext();
        nsd=(NsdManager)this.context.getSystemService(Context.NSD_SERVICE);
    }
    public synchronized void find(String expectedId,Callback callback) {
        stop(); stopped=false;
        if(nsd==null) { callback.onFailure("Nearby discovery is unavailable on this Android device."); return; }
        WifiManager wifi=(WifiManager)context.getSystemService(Context.WIFI_SERVICE);
        if(wifi!=null) try {
            lock=wifi.createMulticastLock("PredropPairingDiscovery");
            lock.setReferenceCounted(false); lock.acquire();
        } catch(RuntimeException ignored) { lock=null; }
        listener=new NsdManager.DiscoveryListener() {
            @Override public void onDiscoveryStarted(String type) { }
            @Override public void onServiceFound(NsdServiceInfo service) {
                if(service==null || !PairingAdvertiser.SERVICE_TYPE.equals(service.getServiceType())) return;
                String key=service.getServiceName();
                synchronized(PairingDeviceDiscovery.this) {
                    if(stopped || key==null || !resolving.add(key)) return;
                }
                try {
                    nsd.resolveService(service,new NsdManager.ResolveListener() {
                        @Override public void onResolveFailed(NsdServiceInfo s,int e) {
                            synchronized(PairingDeviceDiscovery.this){resolving.remove(key);}
                        }
                        @Override public void onServiceResolved(NsdServiceInfo s) {
                            String host=null,name="Predrop device"; int port=0;
                            synchronized(PairingDeviceDiscovery.this) {
                                resolving.remove(key);
                                if(stopped || s==null || s.getHost()==null || s.getPort()<=0) return;
                                byte[] raw=s.getAttributes().get("deviceId");
                                if(raw==null || !expectedId.equals(new String(raw,java.nio.charset.StandardCharsets.UTF_8))) return;
                                byte[] n=s.getAttributes().get("deviceName");
                                if(n!=null) name=new String(n,java.nio.charset.StandardCharsets.UTF_8);
                                host=s.getHost().getHostAddress(); port=s.getPort();
                                stop();
                            }
                            final String foundName=name,foundHost=host; final int foundPort=port;
                            main.post(() -> callback.onFound(foundName,foundHost,foundPort));
                        }
                    });
                } catch(RuntimeException e) { synchronized(PairingDeviceDiscovery.this){resolving.remove(key);} }
            }
            @Override public void onServiceLost(NsdServiceInfo s) { }
            @Override public void onStartDiscoveryFailed(String type,int error) {
                stop(); main.post(() -> callback.onFailure("Nearby search failed. Check both devices are on the same Wi-Fi or hotspot, then retry."));
            }
            @Override public void onStopDiscoveryFailed(String type,int error) { }
            @Override public void onDiscoveryStopped(String type) { }
        };
        try { nsd.discoverServices(PairingAdvertiser.SERVICE_TYPE,NsdManager.PROTOCOL_DNS_SD,listener); }
        catch(RuntimeException e) { stop(); callback.onFailure("Could not start nearby pairing search. Try again."); return; }
        timeout=() -> {
            synchronized(PairingDeviceDiscovery.this) { if(stopped) return; stop(); }
            callback.onFailure("Could not find that username nearby. Keep the other device on its Pairing screen and retry.");
        };
        main.postDelayed(timeout,25000L);
    }
    public synchronized void stop() {
        stopped=true;
        if(timeout!=null) { main.removeCallbacks(timeout); timeout=null; }
        if(nsd!=null && listener!=null)
            try { nsd.stopServiceDiscovery(listener); } catch(RuntimeException ignored) { }
        listener=null; resolving.clear();
        if(lock!=null) { try { if(lock.isHeld()) lock.release(); } catch(RuntimeException ignored) { } lock=null; }
    }
}