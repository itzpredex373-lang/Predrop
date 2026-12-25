package app.predrop.network;

import android.content.Context;
import android.security.KeyPairGeneratorSpec;

import java.math.BigInteger;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.Calendar;
import java.util.Date;

import javax.net.ssl.KeyManager;
import javax.net.ssl.KeyManagerFactory;
import javax.security.auth.x500.X500Principal;

/** Persistent self-signed TLS identity backed by Android Keystore. */
public final class LocalTlsIdentity {
    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String ALIAS = "predrop.local-tls.identity.v1";
    private final Context context;

    public LocalTlsIdentity(Context context) {
        this.context = context.getApplicationContext();
    }

    public synchronized void ensureCreated() throws Exception {
        KeyStore store = KeyStore.getInstance(KEYSTORE);
        store.load(null);
        if (store.containsAlias(ALIAS)) return;

        Calendar start = Calendar.getInstance();
        start.add(Calendar.DAY_OF_YEAR, -1);
        Calendar end = Calendar.getInstance();
        end.add(Calendar.YEAR, 8);
        byte[] serialBytes = new byte[16];
        new SecureRandom().nextBytes(serialBytes);
        serialBytes[0] &= 0x7f;
        BigInteger serial = new BigInteger(1, serialBytes);
        if (serial.signum() == 0) serial = BigInteger.ONE;

        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA", KEYSTORE);
        generator.initialize(new KeyPairGeneratorSpec.Builder(context)
                .setAlias(ALIAS)
                .setSubject(new X500Principal("CN=Predrop Local Device"))
                .setSerialNumber(serial)
                .setStartDate(start.getTime())
                .setEndDate(end.getTime())
                .setKeySize(2048)
                .build());
        generator.generateKeyPair();
    }

    public synchronized X509Certificate certificate() throws Exception {
        ensureCreated();
        KeyStore store = KeyStore.getInstance(KEYSTORE);
        store.load(null);
        java.security.cert.Certificate cert = store.getCertificate(ALIAS);
        if (!(cert instanceof X509Certificate)) throw new IllegalStateException("Predrop TLS certificate is unavailable.");
        X509Certificate x509 = (X509Certificate) cert;
        x509.checkValidity();
        return x509;
    }

    public synchronized KeyManager[] keyManagers() throws Exception {
        ensureCreated();
        KeyStore store = KeyStore.getInstance(KEYSTORE);
        store.load(null);
        KeyManagerFactory factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        factory.init(store, null);
        return factory.getKeyManagers();
    }

    public synchronized byte[] certificatePin() throws Exception {
        return PinnedTls.certificatePin(certificate());
    }

    public synchronized String certificatePinHex() throws Exception {
        return PinnedTls.pinHex(certificatePin());
    }
}
