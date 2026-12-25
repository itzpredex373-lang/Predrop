package app.predrop.security;

import org.junit.Test;
import static org.junit.Assert.*;

public class PairingTicketLifetimeTest {
    @Test public void reciprocalTicketCannotExtendOriginalExpiry() throws Exception {
        byte[] pin = new byte[32];
        PairingTicket original = PairingTicket.create("device-a", "Phone A", 1_000L, pin);
        PairingTicket reciprocal = PairingTicket.createReciprocal(
                "device-b", "Phone B", 119_000L, original, pin);
        assertEquals(original.expiresAt, reciprocal.expiresAt);
        original.destroy();
        reciprocal.destroy();
    }

    @Test public void reciprocalTicketUsesEarlierOfLocalAndOriginalExpiry() throws Exception {
        byte[] pin = new byte[32];
        PairingTicket original = PairingTicket.create("device-a", "Phone A", 1_000L, pin);
        PairingTicket reciprocal = PairingTicket.createReciprocal(
                "device-b", "Phone B", 50_000L, original, pin);
        assertEquals(121_000L, reciprocal.expiresAt);
        original.destroy();
        reciprocal.destroy();
    }
}
