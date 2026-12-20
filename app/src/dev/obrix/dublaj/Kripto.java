package dev.obrix.dublaj;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/** Saf Java: ECDSA P-256 imza, SHA-256, Base64/hex. Android 26+ ve masaüstü JVM'de aynı çalışır. */
public final class Kripto {
    private static final SecureRandom RND = new SecureRandom();

    private Kripto() {
    }

    public static KeyPair anahtarCifti() {
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
            g.initialize(new ECGenParameterSpec("secp256r1"), RND);
            return g.generateKeyPair();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static String imzala(PrivateKey ozel, String metin) {
        try {
            Signature s = Signature.getInstance("SHA256withECDSA");
            s.initSign(ozel);
            s.update(metin.getBytes(StandardCharsets.UTF_8));
            return b64(s.sign());
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static boolean dogrula(PublicKey acik, String metin, String imzaB64) {
        try {
            if (acik == null || metin == null || imzaB64 == null) return false;
            Signature s = Signature.getInstance("SHA256withECDSA");
            s.initVerify(acik);
            s.update(metin.getBytes(StandardCharsets.UTF_8));
            return s.verify(b64c(imzaB64));
        } catch (Exception e) {
            return false;
        }
    }

    public static String acikB64(PublicKey k) {
        return b64(k.getEncoded());
    }

    public static String ozelB64(PrivateKey k) {
        return b64(k.getEncoded());
    }

    public static PublicKey acikAnahtar(String b64) {
        try {
            return KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(b64c(b64)));
        } catch (Exception e) {
            return null;
        }
    }

    public static PrivateKey ozelAnahtar(String b64) {
        try {
            return KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(b64c(b64)));
        } catch (Exception e) {
            return null;
        }
    }

    /** Düğüm kimliği: genel anahtarın (X.509) SHA-256'sının ilk 8 baytı, 16 hex hane. */
    public static String dugumId(PublicKey k) {
        return dugumId(k.getEncoded());
    }

    public static String dugumId(String pubB64) {
        PublicKey k = acikAnahtar(pubB64);
        return k == null ? "" : dugumId(k);
    }

    public static String dugumId(byte[] pubKodlu) {
        return hex(sha256(pubKodlu)).substring(0, 16);
    }

    public static byte[] sha256(byte[]... parcalar) {
        try {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            for (byte[] p : parcalar) d.update(p);
            return d.digest();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static byte[] sha256(String s) {
        return sha256(s.getBytes(StandardCharsets.UTF_8));
    }

    public static String sha256Hex(String s) {
        return hex(sha256(s));
    }

    public static String hex(byte[] b) {
        char[] h = "0123456789abcdef".toCharArray();
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) {
            sb.append(h[(x >> 4) & 15]).append(h[x & 15]);
        }
        return sb.toString();
    }

    public static byte[] hexCoz(String s) {
        if (s == null || (s.length() & 1) != 0) return null;
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int a = Character.digit(s.charAt(i * 2), 16);
            int b = Character.digit(s.charAt(i * 2 + 1), 16);
            if (a < 0 || b < 0) return null;
            out[i] = (byte) ((a << 4) | b);
        }
        return out;
    }

    public static String b64(byte[] b) {
        return Base64.getEncoder().encodeToString(b);
    }

    public static byte[] b64c(String s) {
        if (s == null) return null;
        try {
            return Base64.getDecoder().decode(s);
        } catch (Exception e) {
            return null;
        }
    }

    public static byte[] rastgele(int n) {
        byte[] b = new byte[n];
        RND.nextBytes(b);
        return b;
    }

    public static String rastgeleHex(int bayt) {
        return hex(rastgele(bayt));
    }

}
