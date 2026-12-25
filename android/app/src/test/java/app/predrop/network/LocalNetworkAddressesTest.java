package app.predrop.network;

import org.junit.Test;
import java.net.InetAddress;
import static org.junit.Assert.*;

public class LocalNetworkAddressesTest {
    @Test public void acceptsPrivateIpv4Only() throws Exception {
        assertTrue(LocalNetworkAddresses.isPrivateLocalAddress(InetAddress.getByName("192.168.1.20")));
        assertTrue(LocalNetworkAddresses.isPrivateLocalAddress(InetAddress.getByName("10.0.0.4")));
        assertTrue(LocalNetworkAddresses.isPrivateLocalAddress(InetAddress.getByName("172.20.4.2")));
        assertFalse(LocalNetworkAddresses.isPrivateLocalAddress(InetAddress.getByName("8.8.8.8")));
        assertFalse(LocalNetworkAddresses.isPrivateLocalAddress(InetAddress.getByName("172.32.0.1")));
    }
}
