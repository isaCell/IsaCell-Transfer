package com.isacell.transfer;

import android.content.*;
import android.content.pm.*;
import android.database.Cursor;
import android.net.Uri;
import android.util.Base64;
import org.json.*;
import java.io.*;
import java.util.*;

/** Contactos, llamadas, calendario y apps. */
final class Data {
    private static final String[] KINDS = {
        "vnd.android.cursor.item/name", "vnd.android.cursor.item/phone_v2", "vnd.android.cursor.item/email_v2",
        "vnd.android.cursor.item/postal-address_v2", "vnd.android.cursor.item/organization", "vnd.android.cursor.item/note",
        "vnd.android.cursor.item/website", "vnd.android.cursor.item/contact_event", "vnd.android.cursor.item/nickname",
        "vnd.android.cursor.item/photo"};
    private static final Uri DATA = Uri.parse("content://com.android.contacts/data");
    private static final Uri RAW = Uri.parse("content://com.android.contacts/raw_contacts");
    private static final Uri CALLS = Uri.parse("content://call_log/calls");
    private static final Uri EVENTS = Uri.parse("content://com.android.calendar/events");
    private static final Uri CALENDARS = Uri.parse("content://com.android.calendar/calendars");
    private static final String[] CALL_COLS = {"number", "date", "duration", "type"};
    private static final String[] EVENT_COLS = {"title", "dtstart", "dtend", "duration", "allDay", "eventTimezone",
        "rrule", "rdate", "exdate", "eventLocation", "description"};
    private static final String ACCOUNT = "IsaCell Transfer";

    private static Cursor query(Context c, Uri u, String[] cols, String where, String[] args) throws IOException {
        Cursor q = c.getContentResolver().query(u, cols, where, args, null);
        if (q == null) throw new IOException("El teléfono no entregó los datos");
        return q;
    }

    private static File save(Context c, char type, JSONArray a) throws IOException {
        File f = new File(c.getCacheDir(), "enviar-" + type + ".json");
        try (OutputStream o = new FileOutputStream(f)) { o.write(a.toString().getBytes("UTF-8")); }
        return f;
    }

    private static JSONArray load(File f) throws IOException, JSONException {
        byte[] b = new byte[(int) f.length()];
        try (DataInputStream in = new DataInputStream(new FileInputStream(f))) { in.readFully(b); }
        return new JSONArray(new String(b, "UTF-8"));
    }

    static int[] count = new int[3];

    static File contacts(Context c) throws Exception {
        String[] cols = new String[18];
        cols[0] = "contact_id"; cols[1] = "mimetype"; cols[2] = "display_name";
        for (int i = 1; i <= 15; i++) cols[i + 2] = "data" + i;
        Map<Long, JSONObject> people = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();
        try (Cursor q = query(c, DATA, cols, null, null)) {
            while (q.moveToNext()) {
                String mime = q.getString(1);
                if (!Arrays.asList(KINDS).contains(mime)) continue;
                long id = q.getLong(0);
                JSONObject row = new JSONObject().put("mimetype", mime);
                for (int i = 1; i <= 14; i++) {
                    String v = q.getString(i + 2);
                    if (v != null) row.put("data" + i, v);
                }
                if (mime.endsWith("/photo")) {
                    byte[] photo = q.getBlob(17);
                    if (photo == null) continue;
                    row = new JSONObject().put("mimetype", mime).put("photo", Base64.encodeToString(photo, Base64.NO_WRAP));
                }
                // el mismo contacto de varias cuentas repite filas
                if (!seen.add(id + "|" + mime + "|" + (mime.endsWith("/name") || mime.endsWith("/photo") ? "" : row.optString("data1")))) continue;
                JSONObject p = people.get(id);
                if (p == null) people.put(id, p = new JSONObject().put("name", q.getString(2)).put("rows", new JSONArray()));
                p.getJSONArray("rows").put(row);
            }
        }
        count[0] = people.size();
        return save(c, Xfer.CONTACTS, new JSONArray(people.values()));
    }

    private static String personKey(String name, String phone) {
        String d = phone == null ? "" : phone.replaceAll("\\D", "");
        return (name == null ? "" : name.trim().toLowerCase(Locale.ROOT)) + "|" + (d.length() > 8 ? d.substring(d.length() - 8) : d);
    }

    static int importContacts(Context c, File f) throws Exception {
        Set<String> have = new HashSet<>();
        try (Cursor q = query(c, DATA, new String[]{"display_name", "mimetype", "data1"}, null, null)) {
            while (q.moveToNext()) {
                have.add(personKey(q.getString(0), ""));
                if (KINDS[1].equals(q.getString(1))) have.add(personKey(q.getString(0), q.getString(2)));
            }
        }
        JSONArray all = load(f);
        ArrayList<ContentProviderOperation> ops = new ArrayList<>();
        int added = 0, bytes = 0;
        for (int i = 0; i < all.length(); i++) {
            JSONObject p = all.getJSONObject(i);
            JSONArray rows = p.getJSONArray("rows");
            String phone = "";
            for (int k = 0; k < rows.length(); k++)
                if (KINDS[1].equals(rows.getJSONObject(k).getString("mimetype"))) { phone = rows.getJSONObject(k).optString("data1"); break; }
            if (have.contains(personKey(p.optString("name"), phone))) continue;
            int back = ops.size();
            ops.add(ContentProviderOperation.newInsert(RAW).withValue("account_type", null).withValue("account_name", null).build());
            for (int k = 0; k < rows.length(); k++) {
                JSONObject row = rows.getJSONObject(k);
                ContentProviderOperation.Builder b = ContentProviderOperation.newInsert(DATA).withValueBackReference("raw_contact_id", back);
                for (Iterator<String> it = row.keys(); it.hasNext(); ) {
                    String key = it.next();
                    if (key.equals("photo")) {
                        byte[] photo = Base64.decode(row.getString(key), Base64.NO_WRAP);
                        bytes += photo.length;
                        b.withValue("data15", photo);
                    } else b.withValue(key, row.getString(key));
                }
                ops.add(b.build());
            }
            added++;
            if (ops.size() > 100 || bytes > 200_000) { c.getContentResolver().applyBatch("com.android.contacts", ops); ops.clear(); bytes = 0; }
        }
        if (!ops.isEmpty()) c.getContentResolver().applyBatch("com.android.contacts", ops);
        return added;
    }

    private static JSONArray rows(Context c, Uri u, String[] cols, String where, String[] args) throws Exception {
        JSONArray a = new JSONArray();
        try (Cursor q = query(c, u, cols, where, args)) {
            while (q.moveToNext()) {
                JSONObject o = new JSONObject();
                for (int i = 0; i < cols.length; i++) if (q.getString(i) != null) o.put(cols[i], q.getString(i));
                a.put(o);
            }
        }
        return a;
    }

    private static ContentValues values(JSONObject o, String[] cols) {
        ContentValues v = new ContentValues();
        for (String k : cols) if (o.has(k)) v.put(k, o.optString(k));
        return v;
    }

    static File calls(Context c) throws Exception {
        JSONArray a = rows(c, CALLS, CALL_COLS, null, null);
        count[1] = a.length();
        return save(c, Xfer.CALLS, a);
    }

    static int importCalls(Context c, File f) throws Exception {
        Set<String> have = new HashSet<>();
        try (Cursor q = query(c, CALLS, CALL_COLS, null, null)) {
            while (q.moveToNext()) have.add(q.getString(1) + "|" + q.getString(0));
        }
        JSONArray a = load(f);
        List<ContentValues> add = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            if (have.add(o.optString("date") + "|" + o.optString("number"))) add.add(values(o, CALL_COLS));
        }
        if (!add.isEmpty()) c.getContentResolver().bulkInsert(CALLS, add.toArray(new ContentValues[0]));
        return add.size();
    }

    static File calendar(Context c) throws Exception {
        JSONArray a = rows(c, EVENTS, EVENT_COLS, "deleted=0 AND original_id IS NULL", null);
        count[2] = a.length();
        return save(c, Xfer.CALENDAR, a);
    }

    static int importCalendar(Context c, File f) throws Exception {
        long cal = -1;
        try (Cursor q = query(c, CALENDARS, new String[]{"_id"}, "account_name=? AND account_type='LOCAL'", new String[]{ACCOUNT})) {
            if (q.moveToFirst()) cal = q.getLong(0);
        }
        if (cal < 0) {
            ContentValues v = new ContentValues();
            v.put("account_name", ACCOUNT); v.put("account_type", "LOCAL"); v.put("name", ACCOUNT);
            v.put("calendar_displayName", "Importado (IsaCell)"); v.put("calendar_color", 0xff22b8ff);
            v.put("calendar_access_level", 700); v.put("ownerAccount", ACCOUNT); v.put("visible", 1); v.put("sync_events", 1);
            Uri u = c.getContentResolver().insert(CALENDARS.buildUpon().appendQueryParameter("caller_is_syncadapter", "true")
                    .appendQueryParameter("account_name", ACCOUNT).appendQueryParameter("account_type", "LOCAL").build(), v);
            if (u == null) throw new IOException("No se pudo crear el calendario");
            cal = ContentUris.parseId(u);
        }
        Set<String> have = new HashSet<>();
        try (Cursor q = query(c, EVENTS, new String[]{"title", "dtstart"}, "deleted=0", null)) {
            while (q.moveToNext()) have.add(q.getString(0) + "|" + q.getString(1));
        }
        JSONArray a = load(f);
        int added = 0;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            if (!o.has("dtstart") || !have.add((o.has("title") ? o.optString("title") : "null") + "|" + o.optString("dtstart"))) continue;
            ContentValues v = values(o, EVENT_COLS);
            v.put("calendar_id", cal);
            if (!v.containsKey("eventTimezone")) v.put("eventTimezone", TimeZone.getDefault().getID());
            try { if (c.getContentResolver().insert(EVENTS, v) != null) added++; }
            catch (IllegalArgumentException bad) { /* evento incompleto en el origen */ }
        }
        return added;
    }

    static List<Xfer.Item> apps(Context c) {
        List<Xfer.Item> out = new ArrayList<>();
        int n = 0;
        for (ApplicationInfo a : c.getPackageManager().getInstalledApplications(0)) {
            if ((a.flags & ApplicationInfo.FLAG_SYSTEM) != 0 || a.packageName.equals(c.getPackageName()) || a.sourceDir == null) continue;
            out.add(new Xfer.Item(Xfer.APP, a.packageName + "/base.apk", new File(a.sourceDir)));
            if (a.splitSourceDirs != null)
                for (String s : a.splitSourceDirs) out.add(new Xfer.Item(Xfer.APP, a.packageName + "/" + new File(s).getName(), new File(s)));
            n++;
        }
        appCount = n;
        return out;
    }

    static int appCount;
}
