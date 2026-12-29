package com.isacell.transfer;

import java.io.*;
import java.util.*;

/** Protocolo de envío y recepción. Java puro: se prueba en la PC. */
final class Xfer {
    static final char FILE = 'F', CONTACTS = 'C', CALLS = 'L', CALENDAR = 'E', APP = 'A';

    static final class Item {
        final char type; final String path; final long size, mtime; final File file;
        Item(char type, String path, File file) { this(type, path, file.length(), file.lastModified(), file); }
        Item(char type, String path, long size, long mtime, File file) {
            this.type = type; this.path = path; this.size = size; this.mtime = mtime; this.file = file;
        }
    }

    static final class Result {
        int sent, skipped, failed; long bytes;
        final List<Item> received = new ArrayList<>();
    }

    interface Progress { void at(long done, long total, int file, int files, String name); }

    /** Dónde se guarda cada cosa en el teléfono que recibe. null = no se acepta. */
    interface Store {
        File target(char type, String path);
        long free();
        void saved(char type, File f);
    }

    static Result send(Wire w, List<Item> items, Progress p) throws IOException {
        w.out.writeInt(items.size());
        for (Item i : items) {
            w.out.writeByte(i.type); w.out.writeUTF(i.path); w.out.writeLong(i.size); w.out.writeLong(i.mtime);
        }
        w.out.flush();
        if (!w.in.readBoolean()) throw new IOException(w.in.readUTF());
        long[] offset = new long[items.size()];
        long total = 0, done = 0;
        Result r = new Result();
        int files = 0;
        for (int i = 0; i < offset.length; i++) {
            offset[i] = w.in.readLong();
            if (offset[i] >= 0) { total += items.get(i).size - offset[i]; files++; } else r.skipped++;
        }
        byte[] buf = new byte[64 * 1024];
        int n = 0;
        for (int i = 0; i < offset.length; i++) {
            if (offset[i] < 0) continue;
            Item it = items.get(i);
            n++;
            InputStream in = null;
            try {
                in = new FileInputStream(it.file);
                long left = offset[i];
                while (left > 0) { long s = in.skip(left); if (s <= 0) throw new IOException("corto"); left -= s; }
            } catch (IOException e) {
                if (in != null) in.close();
                r.failed++; total -= it.size - offset[i];
                continue;
            }
            w.out.writeByte(1); w.out.writeInt(i);
            long left = it.size - offset[i];
            boolean ok = true;
            try {
                while (left > 0) {
                    int c = -1;
                    if (ok) try { c = in.read(buf, 0, (int) Math.min(buf.length, left)); } catch (IOException e) { c = -1; }
                    // si el archivo cambió se completa con ceros y el receptor lo descarta
                    if (c <= 0) { ok = false; c = (int) Math.min(buf.length, left); Arrays.fill(buf, (byte) 0); }
                    w.out.write(buf, 0, c);
                    left -= c; done += c; r.bytes += c;
                    p.at(done, total, n, files, it.path);
                }
            } finally { in.close(); }
            w.out.writeBoolean(ok);
        }
        w.out.writeByte(0);
        w.out.flush();
        r.sent = w.in.readInt();
        r.skipped = w.in.readInt();
        r.failed += w.in.readInt();   // los que no se pudieron abrir aquí más los que falló el receptor
        return r;
    }

    static Result receive(Wire w, Store store, Progress p) throws IOException {
        int count = w.in.readInt();
        if (count < 0 || count > 500000) throw new IOException("Lista no válida");
        List<Item> items = new ArrayList<>(count);
        File[] target = new File[count];
        long[] offset = new long[count];
        long total = 0;
        Result r = new Result();
        int files = 0;
        Set<String> taken = new HashSet<>();
        for (int i = 0; i < count; i++) {
            char type = (char) w.in.readByte();
            String path = w.in.readUTF();
            long size = w.in.readLong(), mtime = w.in.readLong();
            if (size < 0) throw new IOException("Tamaño no válido");
            items.add(new Item(type, path, size, mtime, null));
            offset[i] = -1;
            if (!safe(path)) { r.failed++; continue; }
            File f = store.target(type, path);
            if (f == null) { r.failed++; continue; }
            if (type == FILE || type == APP) f = free(f, size, mtime, taken, type == APP);
            else f.delete();
            if (f == null) { r.skipped++; continue; }
            target[i] = f;
            File part = part(f, size, mtime);
            offset[i] = part.length() < size ? part.length() : 0;
            total += size - offset[i];
            files++;
        }
        if (total + 50L * 1024 * 1024 > store.free()) {
            w.out.writeBoolean(false);
            w.out.writeUTF("No hay espacio en el teléfono nuevo. Faltan " + size(total + 50L * 1024 * 1024 - store.free()));
            w.out.flush();
            throw new IOException("No hay espacio suficiente");
        }
        w.out.writeBoolean(true);
        for (long o : offset) w.out.writeLong(o);
        w.out.flush();
        byte[] buf = new byte[64 * 1024];
        long done = 0;
        int n = 0;
        while (w.in.readByte() == 1) {
            int i = w.in.readInt();
            if (i < 0 || i >= count || offset[i] < 0) throw new IOException("Archivo no esperado");
            Item it = items.get(i);
            File part = part(target[i], it.size, it.mtime);
            OutputStream out = null;
            try {
                File dir = part.getParentFile();
                if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("carpeta");
                if (offset[i] == 0) part.delete();
                out = new FileOutputStream(part, true);
            } catch (IOException e) { out = null; }
            long left = it.size - offset[i];
            n++;
            try {
                while (left > 0) {
                    int c = w.in.read(buf, 0, (int) Math.min(buf.length, left));
                    if (c < 0) throw new EOFException();
                    if (out != null) try { out.write(buf, 0, c); }
                    catch (IOException e) { out.close(); out = null; }
                    left -= c; done += c; r.bytes += c;
                    p.at(done, total, n, files, it.path);
                }
            } finally { if (out != null) out.close(); }
            boolean ok = w.in.readBoolean();
            offset[i] = -1;
            File f = target[i];
            if (ok && out != null) {
                if (f.exists()) { File old = new File(f.getPath() + ".anterior"); old.delete(); f.renameTo(old); }
                if (part.renameTo(f)) {
                    if (it.mtime > 0) f.setLastModified(it.mtime);
                    r.sent++;
                    r.received.add(new Item(it.type, it.path, it.size, it.mtime, f));
                    store.saved(it.type, f);
                    continue;
                }
            }
            part.delete();
            r.failed++;
        }
        w.out.writeInt(r.sent); w.out.writeInt(r.skipped); w.out.writeInt(r.failed);
        w.out.flush();
        return r;
    }

    private static File part(File f, long size, long mtime) {
        return new File(f.getPath() + "." + size + "-" + (mtime / 1000) + ".itxpart");
    }

    /** null si ya está; si hay otro distinto con ese nombre, busca "nombre (1)". WhatsApp se reemplaza. */
    static File free(File f, long size, long mtime, Set<String> taken, boolean app) {
        // un instalador renombrado "base (1).apk" rompería la instalación: también se reemplaza
        boolean replace = app || f.getPath().replace('\\', '/').contains("com.whatsapp");
        String name = f.getName();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name, ext = dot > 0 ? name.substring(dot) : "";
        File c = f;
        for (int i = 1; ; i++) {
            // algunos teléfonos no dejan poner la fecha: fuera de WhatsApp basta nombre y tamaño
            if (c.isFile() && c.length() == size && (!replace || Math.abs(c.lastModified() - mtime) < 2500)) return null;
            if ((replace || !c.exists()) && taken.add(c.getPath())) return c;
            c = new File(f.getParentFile(), base + " (" + i + ")" + ext);
        }
    }

    /** Ruta relativa sin trucos para salir de la carpeta. */
    static boolean safe(String p) {
        if (p.isEmpty() || p.length() > 1000 || p.startsWith("/") || p.indexOf('\\') >= 0 || p.indexOf('\0') >= 0) return false;
        for (String s : p.split("/", -1)) if (s.isEmpty() || s.equals(".") || s.equals("..")) return false;
        return true;
    }

    static String size(long b) {
        if (b < 1024 * 1024) return Math.max(0, b / 1024) + " KB";
        if (b < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f MB", b / 1048576.0);
        return String.format(Locale.US, "%.2f GB", b / 1073741824.0);
    }
}
