package app.predrop.pairing;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import app.predrop.security.DeviceProfileStore;
import app.predrop.security.InstallationIdentityStore;

/** Advertises the temporary pairing endpoint so a scanned peer can be found by identity, not IP. */
public final class PairingAdvertiser {
    public static final String SERVICE_TYPE="_predrop-pair._tcp.";
    private final NsdManager manager;
    private NsdManager.RegistrationListener registration;
    public interface Listener { void onError(String message); }
    public PairingAdvertiser(Context context) {
        manager=(NsdManager)context.getApplicationContext().getSystemService(Context.NSD_SERVICE);
    }
    public synchronized void start(Context context,int port,Listener listener) {
        if(registration!=null || manager==null) return;
        String id=new InstallationIdentityStore(context).getOrCreateId();
        NsdServiceInfo info=new NsdServiceInfo();
        info.setServiceName("Predrop-Pair-"+id.replace("-","").substring(0,8));
        info.setServiceType(SERVICE_TYPE); info.setPort(port);
        info.setAttribute("deviceId",id);
        info.setAttribute("deviceName",new DeviceProfileStore(context).getDisplayName());
        registration=new NsdManager.RegistrationListener() {
            @Override public void onRegistrationFailed(NsdServiceInfo s,int e) {
                registration=null; if(listener!=null) listener.onError("Could not publish pairing username. Check local Wi-Fi and retry.");
            }
            @Override public void onServiceRegistered(NsdServiceInfo s) { }
            @Override public void onServiceUnregistered(NsdServiceInfo s) { }
            @Override public void onUnregistrationFailed(NsdServiceInfo s,int e) { }
        };
        try { manager.registerService(info,NsdManager.PROTOCOL_DNS_SD,registration); }
        catch(RuntimeException e) { registration=null; if(listener!=null) listener.onError("Could not publish pairing username. Check local Wi-Fi."); }
    }
    public synchronized void stop() {
        if(manager!=null && registration!=null)
            try { manager.unregisterService(registration); } catch(RuntimeException ignored) { }
        registration=null;
    }
}