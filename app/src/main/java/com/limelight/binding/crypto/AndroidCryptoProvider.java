package com.limelight.binding.crypto;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.PKCS8EncodedKeySpec;

import android.content.Context;
import android.util.Base64;

import com.limelight.LimeLog;
import com.limelight.nvstream.http.LimelightCryptoProvider;
import com.limelight.nvstream.jni.MoonBridge;

public class AndroidCryptoProvider implements LimelightCryptoProvider {

    private final File certFile;
    private final File keyFile;
    private final String dataPath;

    private static final Object globalCryptoLock = new Object();
    private static String cachedDataPath;
    private static X509Certificate cachedCert;
    private static PrivateKey cachedKey;
    private static byte[] cachedPemCertBytes;

    public AndroidCryptoProvider(Context c) {
        this.dataPath = c.getApplicationContext().getFilesDir().getAbsolutePath();

        certFile = new File(dataPath + File.separator + "client.crt");
        keyFile = new File(dataPath + File.separator + "client.key");
    }

    private boolean isCacheValidLocked() {
        return cachedCert != null && cachedKey != null && cachedPemCertBytes != null
                && dataPath.equals(cachedDataPath);
    }

    private byte[] loadFileToBytes(File f) {
        if (!f.exists()) {
            return null;
        }

        try (final FileInputStream fin = new FileInputStream(f)) {
            byte[] fileData = new byte[(int) f.length()];
            if (fin.read(fileData) != f.length()) {
                // Failed to read
                fileData = null;
            }
            return fileData;
        } catch (IOException e) {
            return null;
        }
    }

    private boolean loadCertKeyPair() {
        byte[] certBytes = loadFileToBytes(certFile);
        byte[] keyBytes = loadFileToBytes(keyFile);

        // If either file was missing, we definitely can't succeed
        if (certBytes == null || keyBytes == null) {
            LimeLog.info("Missing cert or key; need to generate a new one");
            return false;
        }

        try {
            CertificateFactory certFactory = CertificateFactory.getInstance("X.509");
            X509Certificate loadedCert = (X509Certificate) certFactory.generateCertificate(new ByteArrayInputStream(certBytes));
            KeyFactory keyFactory = KeyFactory.getInstance(loadedCert.getPublicKey().getAlgorithm());
            PrivateKey loadedKey = keyFactory.generatePrivate(new PKCS8EncodedKeySpec(keyBytes));
            cachedCert = loadedCert;
            cachedKey = loadedKey;
            cachedPemCertBytes = certBytes;
            cachedDataPath = dataPath;
        } catch (CertificateException e) {
            // May happen if the cert is corrupt
            LimeLog.warning("Corrupted certificate");
            return false;
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException(e);
        } catch (InvalidKeySpecException e) {
            // May happen if the key is corrupt
            LimeLog.warning("Corrupted key");
            return false;
        }

        return true;
    }

    private static byte[] decodePem(String pem) {
        StringBuilder base64 = new StringBuilder();
        for (String line : pem.split("\n")) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty() && !trimmed.startsWith("-----")) {
                base64.append(trimmed);
            }
        }
        return Base64.decode(base64.toString(), Base64.DEFAULT);
    }

    private static byte[] encodePem(String type, byte[] derBytes) {
        String base64 = Base64.encodeToString(derBytes, Base64.NO_WRAP);
        StringBuilder sb = new StringBuilder();
        sb.append("-----BEGIN ").append(type).append("-----\n");
        for (int i = 0; i < base64.length(); i += 64) {
            sb.append(base64, i, Math.min(i + 64, base64.length())).append('\n');
        }
        sb.append("-----END ").append(type).append("-----\n");
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private boolean generateCertKeyPair() {
        MoonBridge.ClientKeyPair generated = MoonBridge.generateClientKeyPair(null, null, null, 0);
        if (generated == null || generated.clientCertPem == null || generated.clientKeyPem == null) {
            LimeLog.warning("Failed to generate client key pair");
            return false;
        }

        byte[] certBytes = generated.clientCertPem.getBytes(StandardCharsets.UTF_8);
        byte[] keyBytes = decodePem(generated.clientKeyPem);

        try {
            CertificateFactory certFactory = CertificateFactory.getInstance("X.509");
            X509Certificate generatedCert = (X509Certificate) certFactory.generateCertificate(new ByteArrayInputStream(certBytes));
            KeyFactory keyFactory = KeyFactory.getInstance(generatedCert.getPublicKey().getAlgorithm());
            PrivateKey generatedKey = keyFactory.generatePrivate(new PKCS8EncodedKeySpec(keyBytes));
            cachedCert = generatedCert;
            cachedKey = generatedKey;
            cachedPemCertBytes = certBytes;
            cachedDataPath = dataPath;
        } catch (CertificateException | NoSuchAlgorithmException | InvalidKeySpecException e) {
            throw new RuntimeException(e);
        }

        LimeLog.info("Generated a new key pair");

        // Save the resulting pair atomically
        saveCertKeyPair();

        return true;
    }

    private static void writeFileAtomically(File target, byte[] data) throws IOException {
        File tmp = new File(target.getParentFile(), target.getName() + ".tmp");
        try (final FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(data);
            out.flush();
            try {
                out.getFD().sync();
            } catch (IOException ignored) {
            }
        }
        if (target.exists() && !target.delete()) {
            LimeLog.warning("Could not remove existing file before rename: " + target.getName());
        }
        if (!tmp.renameTo(target)) {
            try (final FileOutputStream fallbackOut = new FileOutputStream(target)) {
                fallbackOut.write(data);
                fallbackOut.flush();
            } finally {
                tmp.delete();
            }
        }
    }

    private void saveCertKeyPair() {
        try {
            writeFileAtomically(certFile, cachedPemCertBytes);
            writeFileAtomically(keyFile, cachedKey.getEncoded());

            LimeLog.info("Saved generated key pair to disk");
        } catch (IOException e) {
            // This isn't good because it means we'll have
            // to re-pair next time
            e.printStackTrace();
        }
    }

    public X509Certificate getClientCertificate() {
        // Use a lock here to ensure only one guy will be generating or loading
        // the certificate and key at a time
        synchronized (globalCryptoLock) {
            // Return a loaded cert if we have one
            if (isCacheValidLocked()) {
                return cachedCert;
            }

            // No loaded cert yet, let's see if we have one on disk
            if (loadCertKeyPair()) {
                // Got one
                return cachedCert;
            }

            // Try to generate a new key pair
            if (!generateCertKeyPair()) {
                // Failed
                return null;
            }

            return cachedCert;
        }
    }

    public PrivateKey getClientPrivateKey() {
        // Use a lock here to ensure only one guy will be generating or loading
        // the certificate and key at a time
        synchronized (globalCryptoLock) {
            // Return a loaded key if we have one
            if (isCacheValidLocked()) {
                return cachedKey;
            }

            // No loaded key yet, let's see if we have one on disk
            if (loadCertKeyPair()) {
                // Got one
                return cachedKey;
            }

            // Try to generate a new key pair
            if (!generateCertKeyPair()) {
                // Failed
                return null;
            }

            return cachedKey;
        }
    }

    public byte[] getPemEncodedClientCertificate() {
        synchronized (globalCryptoLock) {
            // Call our helper function to do the cert loading/generation for us
            getClientCertificate();

            // Return a cached value if we have it
            return cachedPemCertBytes;
        }
    }

    @Override
    public byte[] getPemEncodedClientPrivateKey() {
        synchronized (globalCryptoLock) {
            PrivateKey privateKey = getClientPrivateKey();
            if (privateKey == null) {
                return null;
            }

            return encodePem("PRIVATE KEY", privateKey.getEncoded());
        }
    }
}
