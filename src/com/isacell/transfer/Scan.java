package com.isacell.transfer;

import java.io.File;
import java.util.*;

/** Recorre la memoria compartida y separa por categorías. Java puro. */
final class Scan {
    static final String[] NAMES = {"Fotos", "Videos", "Música y audios", "Documentos y otros", "WhatsApp (chats y archivos)"};
    static final int WHATSAPP = 4;

    static List<List<Xfer.Item>> files(File root) {
        List<List<Xfer.Item>> out = new ArrayList<>();
        for (int i = 0; i < NAMES.length; i++) out.add(new ArrayList<Xfer.Item>());
        walk(root, "", out, 0);
        return out;
    }

    private static void walk(File dir, String rel, List<List<Xfer.Item>> out, int depth) {
        File[] list = dir.listFiles();
        if (list == null || depth > 30) return;
        for (File f : list) {
            String name = f.getName(), p = rel + name;
            if (f.isDirectory()) {
                if (p.equals("Android/data") || p.equals("Android/obb") || name.equals(".thumbnails")
                        || name.equals(".trashed") || p.equals("Download/IsaCell Transfer") || isLink(dir, f)) continue;
                walk(f, p + "/", out, depth + 1);
            } else if (f.isFile() && !name.endsWith(".itxpart") && !name.startsWith(".trashed-") && Xfer.safe(p)) {
                out.get(category(p)).add(new Xfer.Item(Xfer.FILE, p, f));
            }
        }
    }

    private static boolean isLink(File dir, File f) {
        try { return !f.getCanonicalFile().equals(new File(dir.getCanonicalFile(), f.getName())); }
        catch (java.io.IOException e) { return true; }
    }

    static int category(String p) {
        String s = p.toLowerCase(Locale.US);
        if (s.startsWith("whatsapp/") || s.startsWith("whatsapp business/")
                || s.startsWith("android/media/com.whatsapp")) return WHATSAPP;
        String e = s.substring(s.lastIndexOf('.') + 1);
        if (" jpg jpeg png gif webp heic heif bmp dng avif ".contains(" " + e + " ")) return 0;
        if (" mp4 mkv mov 3gp avi webm m4v ts ".contains(" " + e + " ")) return 1;
        if (" mp3 m4a aac wav ogg opus flac amr mid wma ".contains(" " + e + " ")) return 2;
        return 3;
    }

    /** Android 11+ busca WhatsApp en Android/media: se mueve la carpeta antigua al lugar nuevo. */
    static String place(String path, int sdk) {
        if (sdk >= 30) {
            if (path.startsWith("WhatsApp/")) return "Android/media/com.whatsapp/" + path;
            if (path.startsWith("WhatsApp Business/")) return "Android/media/com.whatsapp.w4b/" + path;
        }
        return path;
    }
}
