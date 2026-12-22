package xyz.uwutils.backend;

import java.io.UnsupportedEncodingException;
import java.security.MessageDigest;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Small crypto helpers for the challenge-response login. */
final class Crypto {

    private Crypto() {
    }

    static byte[] pbkdf2Sha256(String password, byte[] salt, int iterations, int keyLength) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            byte[] passwordBytes = password.getBytes("UTF-8");
            if (passwordBytes.length == 0) {
                passwordBytes = new byte[]{0};
            }
            mac.init(new SecretKeySpec(passwordBytes, "HmacSHA256"));
            int hashLength = mac.getMacLength();
            int blocks = (keyLength + hashLength - 1) / hashLength;
            byte[] output = new byte[blocks * hashLength];
            byte[] saltBlock = new byte[salt.length + 4];
            System.arraycopy(salt, 0, saltBlock, 0, salt.length);
            for (int block = 1; block <= blocks; ++block) {
                saltBlock[salt.length] = (byte) (block >>> 24);
                saltBlock[salt.length + 1] = (byte) (block >>> 16);
                saltBlock[salt.length + 2] = (byte) (block >>> 8);
                saltBlock[salt.length + 3] = (byte) block;
                byte[] u = mac.doFinal(saltBlock);
                byte[] t = u.clone();
                for (int round = 1; round < iterations; ++round) {
                    u = mac.doFinal(u);
                    for (int i = 0; i < t.length; ++i) {
                        t[i] ^= u[i];
                    }
                }
                System.arraycopy(t, 0, output, (block - 1) * hashLength, hashLength);
            }
            byte[] result = new byte[keyLength];
            System.arraycopy(output, 0, result, 0, keyLength);
            return result;
        } catch (Exception exception) {
            throw new IllegalStateException("PBKDF2 unavailable", exception);
        }
    }

    static String hmacSha256Hex(byte[] key, String message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return hexEncode(mac.doFinal(message.getBytes("UTF-8")));
        } catch (Exception exception) {
            throw new IllegalStateException("HMAC unavailable", exception);
        }
    }

    static String sha256Hex(String value) {
        return sha256Hex(value.getBytes(java.nio.charset.Charset.forName("UTF-8")));
    }

    static String sha256Hex(byte[] value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return hexEncode(digest.digest(value));
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    static byte[] hexDecode(String value) {
        if (value == null || (value.length() & 1) != 0) {
            throw new IllegalArgumentException("invalid hex");
        }
        byte[] out = new byte[value.length() / 2];
        for (int i = 0; i < out.length; ++i) {
            int hi = Character.digit(value.charAt(i * 2), 16);
            int lo = Character.digit(value.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) {
                throw new IllegalArgumentException("invalid hex");
            }
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    static String hexEncode(byte[] data) {
        final char[] digits = "0123456789abcdef".toCharArray();
        char[] out = new char[data.length * 2];
        for (int i = 0; i < data.length; ++i) {
            int b = data[i] & 0xFF;
            out[i * 2] = digits[b >>> 4];
            out[i * 2 + 1] = digits[b & 0x0F];
        }
        return new String(out);
    }

    static byte[] utf8(String value) {
        try {
            return value.getBytes("UTF-8");
        } catch (UnsupportedEncodingException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
