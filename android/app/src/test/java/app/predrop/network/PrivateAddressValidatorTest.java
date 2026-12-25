package app.predrop.network;

import org.junit.Test;
import static org.junit.Assert.*;

public class PrivateAddressValidatorTest {
    @Test public void acceptsPrivateIpv4AndLinkLocal() {
        assertTrue(PrivateAddressValidator.isPrivateLiteral("192.168.1.20"));
        assertTrue(PrivateAddressValidator.isPrivateLiteral("10.0.0.2"));
        assertTrue(PrivateAddressValidator.isPrivateLiteral("172.20.10.4"));
        assertTrue(PrivateAddressValidator.isPrivateLiteral("169.254.7.9"));
    }

    @Test public void rejectsPublicAndNonLiteralIpv4() {
        assertFalse(PrivateAddressValidator.isPrivateLiteral("8.8.8.8"));
        assertFalse(PrivateAddressValidator.isPrivateLiteral("172.32.0.1"));
        assertFalse(PrivateAddressValidator.isPrivateLiteral("192.168.1"));
        assertFalse(PrivateAddressValidator.isPrivateLiteral("predrop.local"));
        assertFalse(PrivateAddressValidator.isPrivateLiteral("localhost"));
    }

    @Test public void acceptsOnlyLocalIpv6Ranges() {
        assertTrue(PrivateAddressValidator.isPrivateLiteral("fd12:3456:789a::1"));
        assertFalse(PrivateAddressValidator.isPrivateLiteral("fe80::1234"));
        assertFalse(PrivateAddressValidator.isPrivateLiteral("2001:4860:4860::8888"));
        assertFalse(PrivateAddressValidator.isPrivateLiteral("::1"));
    }

    @Test public void rejectsZoneIdentifiersAndNull() {
        assertFalse(PrivateAddressValidator.isPrivateLiteral("fe80::1%wlan0"));
        assertFalse(PrivateAddressValidator.isPrivateLiteral("192.168.001.1"));
        assertFalse(PrivateAddressValidator.isPrivateLiteral(null));
    }
}
