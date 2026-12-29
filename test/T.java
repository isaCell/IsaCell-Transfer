package com.isacell.transfer;

import java.io.*;
import java.net.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;

public class T {
    static int ok, bad;
    static void check(boolean b, String what) { if (b) ok++; else { bad++; System.out.println("FALLO: " + what); } }
    static File put(File root, String p, int len) throws Exception {
        File f = new File(root, p);
        f.getParentFile().mkdirs();
        byte[] b = new byte[len];
        new Random(p.hashCode()).nextBytes(b);
        Files.write(f.toPath(), b);
        f.setLastModified(1700000000000L);
        return f;
    }
    static boolean same(File a, File b) throws Exception { return Arrays.equals(Files.readAllBytes(a.toPath()), Files.readAllBytes(b.toPath())); }

    static Xfer.Store store(final File root, final long free) {
        return new Xfer.Store() {
            public File target(char t, String p) { return new File(root, Scan.place(p, 34)); }
            public long free() { return free; }
            public void saved(char t, File f) { }
        };
    }

    /** cut: corta la conexión después de esos bytes (0 = no) */
    static Xfer.Result[] run(List<Xfer.Item> items, final Xfer.Store s, String code, String serverCode, final long cut) throws Exception {
        try (ServerSocket ss = new ServerSocket(0)) {
            ExecutorService ex = Executors.newSingleThreadExecutor();
            Future<Xfer.Result> f = ex.submit(() -> {
                try (Socket c = ss.accept()) {
                    c.setSoTimeout(5000);
                    return Xfer.receive(Wire.server(c.getInputStream(), c.getOutputStream(), serverCode), s, (a, b, d, e, n) -> { });
                }
            });
            Xfer.Result sent = null;
            try (Socket c = new Socket("127.0.0.1", ss.getLocalPort())) {
                c.setSoTimeout(5000);
                sent = Xfer.send(Wire.client(c.getInputStream(), c.getOutputStream(), code), items, (done, t, a, b, n) -> {
                    if (cut > 0 && done > cut) try { c.close(); } catch (IOException e) { }
                });
            } catch (IOException e) { }
            Xfer.Result got = null;
            try { got = f.get(20, TimeUnit.SECONDS); } catch (ExecutionException e) { }
            ex.shutdown();
            return new Xfer.Result[]{sent, got};
        }
    }

    public static void main(String[] args) throws Exception {
        File a = Files.createTempDirectory("viejo").toFile(), b = Files.createTempDirectory("nuevo").toFile();
        put(a, "DCIM/Camera/foto con ñ.jpg", 300_000);
        put(a, "Movies/v.mp4", 5_000_000);
        put(a, "Music/c.mp3", 0);
        put(a, "Download/doc.pdf", 262_144);
        put(a, "WhatsApp/Databases/msgstore.db.crypt15", 700_000);
        put(a, "Android/data/x/secreto", 10);
        List<List<Xfer.Item>> s = Scan.files(a);
        check(s.get(0).size() == 1 && s.get(1).size() == 1 && s.get(2).size() == 1 && s.get(3).size() == 1 && s.get(4).size() == 1, "categorías");
        List<Xfer.Item> all = new ArrayList<>();
        for (List<Xfer.Item> l : s) all.addAll(l);
        String code = Wire.newCode();

        Xfer.Result[] r = run(all, store(b, 1L << 40), code, "OTROCODIGO22", 0);
        check(r[0] == null && r[1] == null && b.list().length == 0, "código equivocado no entra");
        r = run(all, store(b, 1000), code, code, 0);
        check(r[0] == null && b.list().length == 0, "sin espacio");

        r = run(all, store(b, 1L << 40), code, code, 2_000_000);
        check(r[0] == null, "corte");
        r = run(all, store(b, 1L << 40), code, code, 0);
        check(r[0] != null && r[1] != null && r[0].failed == 0, "reanuda");
        check(r[0].bytes < 5_000_000 + 1_300_000 && r[0].sent + r[0].skipped == 5, "no repite lo ya recibido " + r[0].bytes + " " + r[0].sent + " " + r[0].skipped);
        for (Xfer.Item i : all) check(same(i.file, new File(b, Scan.place(i.path, 34))), "igual " + i.path);
        check(new File(b, "Android/media/com.whatsapp/WhatsApp/Databases/msgstore.db.crypt15").isFile(), "WhatsApp al lugar nuevo");

        r = run(all, store(b, 1L << 40), code, code, 0);
        check(r[0].sent == 0 && r[0].skipped == 5, "segunda vez no copia");
        put(b, "Download/doc.pdf", 12);
        r = run(all, store(b, 1L << 40), code, code, 0);
        check(r[0].sent == 1 && new File(b, "Download/doc.pdf").length() == 12 && new File(b, "Download/doc (1).pdf").length() == 262_144, "no pisa archivos");

        File evil = put(a, "x.bin", 5);
        r = run(Arrays.asList(new Xfer.Item(Xfer.FILE, "../fuera.bin", evil), new Xfer.Item(Xfer.FILE, "/etc/x", evil)), store(b, 1L << 40), code, code, 0);
        check(r[1].failed == 2 && !new File(b.getParentFile(), "fuera.bin").exists(), "rutas peligrosas");
        check(!Xfer.safe("a/../b") && !Xfer.safe("a//b") && Xfer.safe("a/..b"), "safe");

        File big = new File(a, "Movies/grande.mp4");
        try (RandomAccessFile f = new RandomAccessFile(big, "rw")) { f.setLength(400L << 20); }
        long t = System.nanoTime();
        r = run(Arrays.asList(new Xfer.Item(Xfer.FILE, "Movies/grande.mp4", big)), store(b, 1L << 40), code, code, 0);
        System.out.printf("400 MB cifrados en %.1f s%n", (System.nanoTime() - t) / 1e9);
        check(r[0].sent == 1, "grande");
        big.delete(); new File(b, "Movies/grande.mp4").delete();
        System.out.println(ok + " bien, " + bad + " mal");
        System.exit(bad == 0 ? 0 : 1);
    }
}
