package app.predrop.network;

import java.net.Inet6Address;
import java.net.InetAddress;

/** Numeric private/local address validation for manual peer connections. */
public final class PrivateAddressValidator {
    private PrivateAddressValidator() { }

    public static boolean isPrivateLiteral(String input) {
        if (input == null) return false;
        String value = input.trim();
        if (value.isEmpty() || value.length() > 45 || value.indexOf('%') >= 0) return false;
        if (value.indexOf(':') < 0) return isPrivateIpv4(value);
        // A colon forces numeric IPv6 parsing; hostnames are never resolved.
        try {
            InetAddress address = InetAddress.getByName(value);
            if (!(address instanceof Inet6Address)) return false;
            byte[] b = address.getAddress();
            // ULA has unambiguous local routing. Link-local IPv6 needs an interface scope.
            return (b[0] & 0xfe) == 0xfc; // fc00::/7
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean isPrivateIpv4(String value) {
        String[] parts = value.split("\\.", -1);
        if (parts.length != 4) return false;
        int[] octets = new int[4];
        for (int i = 0; i < 4; i++) {
            if (parts[i].isEmpty() || parts[i].length() > 3
                    || (parts[i].length() > 1 && parts[i].charAt(0) == '0')) return false;
            for (int j = 0; j < parts[i].length(); j++) {
                char ch = parts[i].charAt(j);
                if (ch < '0' || ch > '9') return false;
            }
            try { octets[i] = Integer.parseInt(parts[i]); }
            catch (NumberFormatException e) { return false; }
            if (octets[i] > 255) return false;
        }
        int a = octets[0], b = octets[1];
        return a == 10 || (a == 172 && b >= 16 && b <= 31)
                || (a == 192 && b == 168) || (a == 169 && b == 254);
    }
}
