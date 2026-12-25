package app.predrop.network;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;

import app.predrop.security.InstallationIdentityStore;
import app.predrop.security.DeviceProfileStore;

/** Publishes the Predrop TCP endpoint for local-network discovery. */
public final class DeviceAdvertiser {
    public interface Listener { void onRegistered(String serviceName); void onError(String message); }
    private final NsdManager manager;
    private NsdManager.RegistrationListener registration;

    public DeviceAdvertiser(Context context) {
        manager = (NsdManager) context.getApplicationContext().getSystemService(Context.NSD_SERVICE);
    }

    public synchronized void start(Context context, int port, Listener listener) {
        if (registration != null) return;
        if (manager == null) { listener.onError("Android service advertisement is unavailable."); return; }
        if (port < 1 || port > 65535) { listener.onError("Invalid Predrop port."); return; }

        String id = new InstallationIdentityStore(context).getOrCreateId();
        String shortId = id.replace("-", "").substring(0, 8);
        NsdServiceInfo service = new NsdServiceInfo();
        service.setServiceName("Predrop-" + shortId);
        String displayName = new DeviceProfileStore(context).getDisplayName();
        service.setAttribute("deviceName", displayName.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        service.setServiceType(DeviceDiscovery.SERVICE_TYPE);
        service.setPort(port);
        service.setAttribute("deviceId", id.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        registration = new NsdManager.RegistrationListener() {
            @Override public void onRegistrationFailed(NsdServiceInfo info, int errorCode) {
                registration = null;
                listener.onError("Predrop discovery advertisement failed (" + errorCode + ").");
            }
            @Override public void onServiceRegistered(NsdServiceInfo info) {
                listener.onRegistered(info.getServiceName());
            }
            @Override public void onServiceUnregistered(NsdServiceInfo info) { }
            @Override public void onUnregistrationFailed(NsdServiceInfo info, int errorCode) {
                listener.onError("Predrop advertisement could not stop (" + errorCode + ").");
            }
        };
        manager.registerService(service, NsdManager.PROTOCOL_DNS_SD, registration);
    }

    public synchronized void stop() {
        if (registration == null || manager == null) return;
        try { manager.unregisterService(registration); } catch (RuntimeException ignored) { }
        registration = null;
    }
}
