package com.isacell.transfer;

import java.io.*;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Canal cifrado (AES-GCM) con la clave que viaja en el código QR. */
final class Wire {
    static final int CHUNK = 256 * 1024;
    private static final byte[] MAGIC = {'I', 'T', 'X', '1'};
    final DataInputStream in;
    final DataOutputStream out;

    private Wire(InputStream i, OutputStream o) { in = new DataInputStream(i); out = new DataOutputStream(o); }

    static String newCode() {
        String abc = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 12; i++) b.append(abc.charAt(r.nextInt(abc.length())));
        return b.toString();
    }

    static Wire client(InputStream i, OutputStream o, String code) throws IOException {
        byte[] cn = random(), sn = new byte[16];
        o.write(MAGIC); o.write(cn); o.flush();
        new DataInputStream(i).readFully(sn);
        return new Wire(new In(i, key(code, "s2c", cn, sn)), new Out(o, key(code, "c2s", cn, sn)));
    }

    static Wire server(InputStream i, OutputStream o, String code) throws IOException {
        byte[] m = new byte[4], cn = new byte[16], sn = random();
        DataInputStream d = new DataInputStream(i);
        d.readFully(m);
        if (!java.util.Arrays.equals(m, MAGIC)) throw new IOException("No es IsaCell Transfer");
        d.readFully(cn);
        o.write(sn); o.flush();
        return new Wire(new In(i, key(code, "c2s", cn, sn)), new Out(o, key(code, "s2c", cn, sn)));
    }

    private static byte[] random() { byte[] b = new byte[16]; new SecureRandom().nextBytes(b); return b; }

    private static SecretKeySpec key(String code, String dir, byte[] cn, byte[] sn) throws IOException {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(code.getBytes("UTF-8"), "HmacSHA256"));
            m.update(dir.getBytes("UTF-8")); m.update(cn); m.update(sn);
            return new SecretKeySpec(m.doFinal(), "AES");
        } catch (GeneralSecurityException e) { throw new IOException(e); }
    }

    private static byte[] crypt(int mode, SecretKeySpec k, long n, byte[] data, int len) throws IOException {
        try {
            byte[] iv = new byte[12];
            for (int i = 0; i < 8; i++) iv[11 - i] = (byte) (n >>> (8 * i));
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(mode, k, new GCMParameterSpec(128, iv));
            return c.doFinal(data, 0, len);
        } catch (GeneralSecurityException e) { throw new IOException("Código incorrecto o datos dañados"); }
    }

    private static final class Out extends OutputStream {
        private final DataOutputStream o; private final SecretKeySpec k;
        private final byte[] buf = new byte[CHUNK]; private int n; private long count;
        Out(OutputStream o, SecretKeySpec k) { this.o = new DataOutputStream(o); this.k = k; }
        @Override public void write(int b) throws IOException { if (n == CHUNK) send(); buf[n++] = (byte) b; }
        @Override public void write(byte[] b, int off, int len) throws IOException {
            while (len > 0) {
                if (n == CHUNK) send();
                int c = Math.min(len, CHUNK - n);
                System.arraycopy(b, off, buf, n, c);
                n += c; off += c; len -= c;
            }
        }
        private void send() throws IOException {
            if (n == 0) return;
            byte[] e = crypt(Cipher.ENCRYPT_MODE, k, count++, buf, n);
            o.writeInt(e.length); o.write(e); n = 0;
        }
        @Override public void flush() throws IOException { send(); o.flush(); }
    }

    private static final class In extends InputStream {
        private final DataInputStream i; private final SecretKeySpec k;
        private byte[] plain = new byte[0]; private int pos; private long count;
        In(InputStream i, SecretKeySpec k) { this.i = new DataInputStream(i); this.k = k; }
        private void fill() throws IOException {
            while (pos == plain.length) {
                int len = i.readInt();
                if (len < 17 || len > CHUNK + 16) throw new IOException("Datos no válidos");
                byte[] e = new byte[len];
                i.readFully(e);
                plain = crypt(Cipher.DECRYPT_MODE, k, count++, e, len); pos = 0;
            }
        }
        @Override public int read() throws IOException { fill(); return plain[pos++] & 255; }
        @Override public int read(byte[] b, int off, int len) throws IOException {
            if (len == 0) return 0;
            fill();
            int c = Math.min(len, plain.length - pos);
            System.arraycopy(plain, pos, b, off, c);
            pos += c;
            return c;
        }
    }
}
