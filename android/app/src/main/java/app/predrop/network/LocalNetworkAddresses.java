package app.predrop.network;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

/** Enumerates private/local interface addresses only; public mobile-data interfaces are excluded. */
public final class LocalNetworkAddresses {
    private LocalNetworkAddresses() { }

    public static List<InetAddress> getLocalAddresses() throws Exception {
        List<InetAddress> result = new ArrayList<>();
        Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
        if (interfaces == null) return result;
        while (interfaces.hasMoreElements()) {
            NetworkInterface network = interfaces.nextElement();
            try {
                if (!network.isUp() || network.isLoopback() || network.isVirtual()) continue;
                String name = network.getName().toLowerCase(java.util.Locale.ROOT);
                if (name.startsWith("rmnet") || name.startsWith("ccmni")
                        || name.startsWith("pdp") || name.startsWith("wwan")) continue;
                Enumeration<InetAddress> addresses = network.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress address = addresses.nextElement();
                    if (isPrivateLocalAddress(address) && !result.contains(address)) result.add(address);
                }
            } catch (Exception ignored) { }
        }
        return Collections.unmodifiableList(result);
    }

    public static boolean isPrivateLocalAddress(InetAddress address) {
        if (address == null || address.isAnyLocalAddress() || address.isLoopbackAddress()
                || address.isMulticastAddress()) return false;
        byte[] b = address.getAddress();
        if (b.length == 4) {
            int a = b[0] & 0xff, second = b[1] & 0xff;
            return a == 10
                    || (a == 172 && second >= 16 && second <= 31)
                    || (a == 192 && second == 168)
                    || (a == 169 && second == 254);
        }
        if (b.length == 16) {
            int first = b[0] & 0xff;
            return (first & 0xfe) == 0xfc // IPv6 unique-local fc00::/7
                    || (first == 0xfe && ((b[1] & 0xc0) == 0x80)); // fe80::/10
        }
        return false;
    }
}
