package com.isacell.transfer;

import android.location.LocationManager;
import android.net.wifi.WifiManager;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.*;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.*;
import javax.net.SocketFactory;

public class Main extends Activity {
    private static final int LINE = 0xff222c45, BG = 0xff06080f, CARD = 0xff101625, TEXT = 0xffeaf0ff, DIM = 0xff8b95b0, CYAN = 0xff22e6ff, VIOLET = 0xff8b5cf6;
    private static final int PORT = 47990;
    private LinearLayout page;
    private Runnable afterPermission, afterResume, back;
    private Qr.Reader camera;
    private volatile boolean busy;
    private volatile ServerSocket server;
    private volatile Socket socket;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile int session;   // cambia al cancelar: los hilos viejos ya no tocan la pantalla

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(BG));
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        home();
    }

    // ---------- piezas de pantalla ----------

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private void begin(String title, Runnable goBack) {
        stopCamera();
        back = goBack;
        ScrollView s = new ScrollView(this);
        s.setBackgroundColor(BG);
        s.setFillViewport(true);
        s.setFitsSystemWindows(true);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20), dp(24), dp(20), dp(24));
        s.addView(page);
        setContentView(s);
        TextView t = text(title, 24, CYAN);
        t.setTypeface(android.graphics.Typeface.create("sans-serif-medium", 0));
        t.setLetterSpacing(0.06f);
        View line = new View(this);
        line.setBackground(round(CYAN, VIOLET));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(56), dp(4));
        p.bottomMargin = dp(10);
        page.addView(line, p);
    }

    private TextView text(CharSequence s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setPadding(0, dp(6), 0, dp(6));
        t.setLineSpacing(dp(2), 1f);
        page.addView(t);
        return t;
    }

    private GradientDrawable round(int... colors) {
        GradientDrawable g = colors.length > 1 ? new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors) : new GradientDrawable();
        if (colors.length == 1) g.setColor(colors[0]);
        g.setCornerRadius(dp(16));
        return g;
    }

    /** Fondo con efecto al tocar. */
    private RippleDrawable touch(GradientDrawable g) {
        return new RippleDrawable(ColorStateList.valueOf(0x40ffffff), g, null);
    }

    private GradientDrawable outlined() {
        GradientDrawable g = round(CARD);
        g.setStroke(dp(1), LINE);
        return g;
    }

    private void add(View v, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(top);
        page.addView(v, p);
    }

    private Button button(String label, boolean primary, Runnable run) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(primary ? BG : TEXT);
        b.setBackground(touch(primary ? round(CYAN, VIOLET) : outlined()));
        b.setStateListAnimator(null);
        b.setMinHeight(dp(52));
        b.setPadding(dp(16), dp(14), dp(16), dp(14));
        add(b, 12);
        b.setOnClickListener(v -> run.run());
        return b;
    }

    /** Tarjeta grande: título y explicación. */
    private void card(String title, String sub, int accent, Runnable run) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = round(CARD);
        g.setStroke(dp(2), accent);
        box.setBackground(touch(g));
        box.setPadding(dp(20), dp(18), dp(20), dp(18));
        TextView a = new TextView(this);
        a.setText(title);
        a.setTextSize(22);
        a.setTextColor(accent);
        a.setTypeface(android.graphics.Typeface.create("sans-serif-medium", 0));
        box.addView(a);
        TextView b = new TextView(this);
        b.setText(sub);
        b.setTextSize(14);
        b.setTextColor(DIM);
        box.addView(b);
        box.setClickable(true);
        box.setFocusable(true);
        box.setOnClickListener(v -> run.run());
        add(box, 14);
    }

    /** Dos botones en la misma fila. */
    private void pair(String a, Runnable first, String b, Runnable second) {
        LinearLayout line = new LinearLayout(this);
        Button x = button(a, false, first), y = button(b, false, second);
        page.removeView(x);
        page.removeView(y);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1), q = new LinearLayout.LayoutParams(0, -2, 1);
        q.leftMargin = dp(10);
        line.addView(x, p);
        line.addView(y, q);
        add(line, 10);
    }

    private CheckBox check() {
        CheckBox c = new CheckBox(this);
        c.setTextColor(TEXT);
        c.setButtonTintList(ColorStateList.valueOf(CYAN));
        return c;
    }

    private void home() {
        busy = false;
        afterResume = null;
        begin("ISACELL TRANSFER", null);
        text("Pasa tus datos de un teléfono a otro por Wi-Fi, sin internet y sin cables.", 16, DIM);
        card("📤  Enviar", "Este es el teléfono viejo", CYAN, this::askSend);
        card("📥  Recibir", "Este es el teléfono nuevo", VIOLET, this::askReceive);
        TextView how = text("1.  Instala la app en los dos teléfonos.\n2.  En el nuevo toca Recibir.\n3.  En el viejo toca Enviar y escanea el código.", 15, TEXT);
        how.setBackground(round(CARD));
        how.setPadding(dp(18), dp(14), dp(18), dp(14));
        ((LinearLayout.LayoutParams) how.getLayoutParams()).topMargin = dp(18);
        button("Ayuda: WhatsApp, correo y lo que no se copia", false, this::help);
        text("IsaCell · Puerto Plata · isacell.store", 12, DIM).setGravity(Gravity.CENTER);
    }

    private void help() {
        begin("AYUDA", this::home);
        text("WhatsApp", 18, TEXT);
        text("Lo más seguro es la función propia de WhatsApp: Ajustes → Chats → Transferir chats.\n\n"
                + "Con esta app: en el viejo, Ajustes → Chats → Copia de seguridad → Guardar. Luego envía «WhatsApp». "
                + "En el nuevo abre WhatsApp después de recibir, usa el MISMO número y toca Restaurar. "
                + "WhatsApp decide si ofrece restaurar; no borres el teléfono viejo hasta ver tus chats.", 15, DIM);
        text("Correo y cuentas", 18, TEXT);
        text("Las cuentas y contraseñas no se pueden copiar. En el nuevo entra en Ajustes → Cuentas y agrega tu Gmail u otro correo: los mensajes vuelven desde el servidor.", 15, DIM);
        text("No se copia", 18, TEXT);
        text("Datos internos de otras apps (partidas, sesiones, bancos), SMS, claves Wi-Fi ni la tarjeta SD. Las apps se envían como instaladores; algunas solo funcionan si se bajan de Play Store.", 15, DIM);
        button("Volver", false, this::home);
    }

    // ---------- permisos ----------

    private boolean has(String p) { return Build.VERSION.SDK_INT < 23 || checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }

    private void need(String[] perms, Runnable then) {
        if (Build.VERSION.SDK_INT >= 23) {
            List<String> missing = new ArrayList<>();
            for (String p : perms) if (!has(p)) missing.add(p);
            if (!missing.isEmpty()) {
                afterPermission = then;
                requestPermissions(missing.toArray(new String[0]), 1);
                return;
            }
        }
        then.run();
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        Runnable next = afterPermission;
        afterPermission = null;
        if (next != null) next.run();
    }

    private boolean allFiles() {
        if (Build.VERSION.SDK_INT < 30) return has(Manifest.permission.WRITE_EXTERNAL_STORAGE);
        try { return (Boolean) Environment.class.getMethod("isExternalStorageManager").invoke(null); }
        catch (Exception e) { return false; }
    }

    private void storage(Runnable then) {
        if (allFiles()) { then.run(); return; }
        if (Build.VERSION.SDK_INT < 30) {
            need(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, () -> {
                if (allFiles()) then.run(); else toast("Sin ese permiso no se pueden copiar los archivos");
            });
            return;
        }
        begin("PERMISO DE ARCHIVOS", this::home);
        text("Para copiar fotos, videos y WhatsApp, activa «Acceso a todos los archivos» para IsaCell Transfer y vuelve.", 16, TEXT);
        button("Abrir el ajuste", true, () -> {
            afterResume = () -> { if (allFiles()) then.run(); else storage(then); };
            try {
                startActivity(new Intent("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION", Uri.parse("package:" + getPackageName())));
            } catch (ActivityNotFoundException e) {
                startActivity(new Intent("android.settings.MANAGE_ALL_FILES_ACCESS_PERMISSION"));
            }
        });
    }

    @Override protected void onResume() {
        super.onResume();
        Runnable r = afterResume;
        if (r != null) { afterResume = null; r.run(); }
    }

    private static final String[] PEOPLE = {Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG, Manifest.permission.READ_CALENDAR};

    // ---------- enviar ----------

    private void askSend() {
        storage(() -> need(PEOPLE, this::look));
    }

    private void look() {
        begin("BUSCANDO…", this::home);
        text("Contando tus archivos. Puede tardar un momento.", 16, DIM);
        final View screen = page;
        new Thread(() -> { try {
            final List<String> labels = new ArrayList<>();
            final List<List<Xfer.Item>> groups = new ArrayList<>();
            List<List<Xfer.Item>> files = Scan.files(Environment.getExternalStorageDirectory());
            for (int i = 0; i < files.size(); i++) {
                labels.add(Scan.NAMES[i] + "\n" + files.get(i).size() + " archivos · " + Xfer.size(total(files.get(i))));
                groups.add(files.get(i));
            }
            String[] names = {"Contactos", "Registro de llamadas", "Calendario"};
            char[] types = {Xfer.CONTACTS, Xfer.CALLS, Xfer.CALENDAR};
            for (int i = 0; i < 3; i++) {
                List<Xfer.Item> one = new ArrayList<>();
                String label = names[i] + "\nsin permiso";
                if (has(PEOPLE[i])) try {
                    File f = i == 0 ? Data.contacts(this) : i == 1 ? Data.calls(this) : Data.calendar(this);
                    if (Data.count[i] > 0) one.add(new Xfer.Item(types[i], types[i] + ".json", f));
                    label = names[i] + "\n" + Data.count[i];
                } catch (Exception e) { label = names[i] + "\nno disponible"; }
                labels.add(label);
                groups.add(one);
            }
            List<Xfer.Item> apps = Data.apps(this);
            labels.add("Aplicaciones (solo instaladores)\n" + Data.appCount + " apps · " + Xfer.size(total(apps)));
            groups.add(apps);
            ui.post(() -> {
                if (page != screen || isFinishing()) return;
                off.clear();
                on = new boolean[groups.size()];
                for (int i = 0; i < on.length; i++) on[i] = !groups.get(i).isEmpty() && i != groups.size() - 1;
                choose(labels, groups);
            });
        } catch (RuntimeException | OutOfMemoryError e) {
            ui.post(() -> { if (page == screen) finished("NO SE PUDO REVISAR", "Android no dejó leer los archivos: " + e.getMessage(), null); });
        } }).start();
    }

    private static long total(List<Xfer.Item> l) {
        long t = 0;
        for (Xfer.Item i : l) t += i.size;
        return t;
    }

    private boolean[] on;                                  // categorías marcadas
    private final Set<Xfer.Item> off = new HashSet<>();    // quitados uno por uno

    private List<Xfer.Item> chosen(List<List<Xfer.Item>> groups) {
        List<Xfer.Item> items = new ArrayList<>();
        for (int i = 0; i < groups.size(); i++)
            if (on[i]) for (Xfer.Item it : groups.get(i)) if (!off.contains(it)) items.add(it);
        return items;
    }

    private void choose(List<String> labels, List<List<Xfer.Item>> groups) {
        begin("¿QUÉ ENVIAR?", this::home);
        final TextView sum = text("", 15, CYAN);
        final Runnable count = () -> {
            List<Xfer.Item> l = chosen(groups);
            sum.setText("Seleccionado: " + l.size() + " elementos · " + Xfer.size(total(l)));
        };
        pair("✓ Marcar todo", () -> { off.clear(); for (int i = 0; i < on.length; i++) on[i] = !groups.get(i).isEmpty(); choose(labels, groups); },
                "Desmarcar todo", () -> { off.clear(); Arrays.fill(on, false); choose(labels, groups); });
        for (int i = 0; i < labels.size(); i++) {
            final int n = i;
            final List<Xfer.Item> g = groups.get(i);
            int out = 0;
            for (Xfer.Item it : g) if (off.contains(it)) out++;
            CheckBox c = check();
            c.setText(labels.get(i) + (on[i] && out > 0 ? "\nElegido: " + Xfer.size(total(g) - total(removed(g))) : ""));
            c.setTextSize(16);
            c.setPadding(dp(8), dp(12), dp(8), dp(12));
            c.setBackground(outlined());
            c.setAlpha(g.isEmpty() ? 0.45f : 1f);
            c.setEnabled(!g.isEmpty());
            c.setChecked(on[i]);
            c.setOnCheckedChangeListener((v, checked) -> {
                on[n] = checked;
                for (Xfer.Item it : g) off.remove(it);
                count.run();
            });
            add(c, 8);
            if (!g.isEmpty() && (g.get(0).type == Xfer.FILE || g.get(0).type == Xfer.APP) && i != Scan.WHATSAPP) {
                TextView one = text("      Elegir uno por uno ›", 14, CYAN);
                one.setOnClickListener(v -> pick(labels, groups, n));
            }
        }
        count.run();
        button("📷  Escanear código del teléfono nuevo", true, () -> {
            List<Xfer.Item> items = chosen(groups);
            if (items.isEmpty()) toast("Marca algo para enviar");
            else need(new String[]{Manifest.permission.CAMERA}, () -> scan(items, () -> choose(labels, groups)));
        });
        button("Escribir el código a mano", false, () -> {
            List<Xfer.Item> items = chosen(groups);
            if (items.isEmpty()) toast("Marca algo para enviar"); else manual(items);
        });
    }

    private List<Xfer.Item> removed(List<Xfer.Item> g) {
        List<Xfer.Item> l = new ArrayList<>();
        for (Xfer.Item it : g) if (off.contains(it)) l.add(it);
        return l;
    }

    private static final class Row {
        String title, where;
        long size, date;
        boolean marked;
        final List<Xfer.Item> items = new ArrayList<>();
    }

    /** Lista para marcar archivo por archivo o app por app. */
    private void pick(List<String> labels, List<List<Xfer.Item>> groups, int n) {
        final Map<String, Row> map = new LinkedHashMap<>();
        for (Xfer.Item it : groups.get(n)) {
            int slash = it.path.lastIndexOf('/');
            boolean app = it.type == Xfer.APP;
            String key = app ? it.path.substring(0, slash) : it.path;
            Row r = map.get(key);
            if (r == null) {
                map.put(key, r = new Row());
                r.title = app ? appName(it.file, key) : it.path.substring(slash + 1);
                r.where = app ? key : slash < 0 ? "Memoria" : it.path.substring(0, slash);
                r.date = it.mtime;
                r.marked = on[n] && !off.contains(it);
            }
            r.size += it.size;
            r.items.add(it);
        }
        final List<Row> rows = new ArrayList<>(map.values());
        Collections.sort(rows, (x, y) -> groups.get(n).get(0).type == Xfer.APP
                ? x.title.compareToIgnoreCase(y.title) : Long.compare(y.date, x.date));

        stopCamera();
        final Runnable done = () -> {
            for (Xfer.Item it : groups.get(n)) off.remove(it);
            boolean any = false;
            for (Row r : rows) if (r.marked) any = true; else off.addAll(r.items);
            on[n] = any;
            if (!any) for (Xfer.Item it : groups.get(n)) off.remove(it);
            choose(labels, groups);
        };
        back = done;
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(BG);
        page.setFitsSystemWindows(true);
        page.setPadding(dp(16), dp(16), dp(16), dp(16));
        final BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return rows.size(); }
            @Override public Object getItem(int i) { return rows.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View old, android.view.ViewGroup parent) {
                CheckBox c = old != null ? (CheckBox) old : check();
                final Row r = rows.get(i);
                c.setOnCheckedChangeListener(null);
                c.setText(r.title + "\n" + Xfer.size(r.size) + " · " + r.where);
                c.setTextColor(TEXT);
                c.setTextSize(15);
                c.setPadding(dp(8), dp(10), dp(8), dp(10));
                c.setChecked(r.marked);
                c.setOnCheckedChangeListener((v, checked) -> r.marked = checked);
                return c;
            }
        };
        TextView head = text(labels.get(n).split("\n")[0], 22, CYAN);
        head.setTypeface(android.graphics.Typeface.create("sans-serif-medium", 0));
        pair("✓ Todo", () -> { for (Row r : rows) r.marked = true; adapter.notifyDataSetChanged(); },
                "Nada", () -> { for (Row r : rows) r.marked = false; adapter.notifyDataSetChanged(); });
        ListView list = new ListView(this);
        list.setAdapter(adapter);
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        button("Listo", true, done);
        setContentView(page);
    }

    private String appName(File apk, String fallback) {
        try {
            PackageManager pm = getPackageManager();
            return String.valueOf(pm.getApplicationInfo(fallback, 0).loadLabel(pm));
        } catch (PackageManager.NameNotFoundException e) { return fallback; }
    }

    private void scan(List<Xfer.Item> items, Runnable goBack) {
        if (!has(Manifest.permission.CAMERA)) { toast("Sin cámara: usa «Escribir el código a mano»"); return; }
        begin("ESCANEA EL CÓDIGO", goBack);
        text("Apunta a la pantalla del teléfono nuevo.", 16, DIM);
        camera = new Qr.Reader(this, code -> {
            try {
                String[] p = code.split("\\|", -1);
                if (p.length != 6 || !p[0].equals("ITX1")) throw new IllegalArgumentException();
                String ssid = new String(android.util.Base64.decode(p[4], android.util.Base64.NO_WRAP), "UTF-8");
                String pass = new String(android.util.Base64.decode(p[5], android.util.Base64.NO_WRAP), "UTF-8");
                send(items, p[1], Arrays.asList(p[3].split(",")), Integer.parseInt(p[2]), ssid, pass);
            } catch (Exception e) {
                toast("Ese código no es de IsaCell Transfer");
                scan(items, goBack);
            }
        });
        int w = getResources().getDisplayMetrics().widthPixels - dp(40);
        page.addView(camera, new LinearLayout.LayoutParams(w, w * 4 / 3));
        button("Volver", false, goBack);
    }

    private EditText field(String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(type);
        e.setTextColor(TEXT);
        e.setHintTextColor(DIM);
        e.setBackground(outlined());
        e.setPadding(dp(16), dp(14), dp(16), dp(14));
        add(e, 12);
        return e;
    }

    private void manual(List<Xfer.Item> items) {
        begin("CÓDIGO A MANO", this::home);
        text("Si el teléfono nuevo muestra una red, conecta este a esa red en Ajustes → Wi-Fi. Luego escribe lo que ves allá.", 15, DIM);
        EditText ip = field("Dirección (ej. 192.168.49.1)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        EditText code = field("Código de 12 letras y números", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        button("Enviar", true, () -> {
            String a = ip.getText().toString().trim(), k = code.getText().toString().replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
            if (!a.matches("\\d{1,3}(\\.\\d{1,3}){3}") || k.length() != 12) { toast("Revisa la dirección y el código"); return; }
            send(items, k, Collections.singletonList(a), PORT, "", "");
        });
    }

    private TextView status, detail;
    private ProgressBar bar;
    private TextView percent;

    private void working(String title) {
        begin(title, null);
        percent = text("0 %", 56, TEXT);
        percent.setGravity(Gravity.CENTER);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgressTintList(ColorStateList.valueOf(CYAN));
        bar.setScaleY(2.5f);
        add(bar, 4);
        status = text("Preparando…", 17, CYAN);
        detail = text("", 14, DIM);
        text("No cierres la app ni alejes los teléfonos.", 14, DIM);
        button("Cancelar", false, () -> { closeAll(); home(); });
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private Xfer.Progress progress(final int my) {
        final long[] mark = {System.currentTimeMillis(), 0};
        return (done, total, n, files, name) -> {
            long now = System.currentTimeMillis();
            if (now - mark[0] < 400 && done < total) return;
            final long speed = (done - mark[1]) * 1000 / Math.max(1, now - mark[0]);
            mark[0] = now; mark[1] = done;
            ui.post(() -> {
                if (my != session) return;
                int permille = total == 0 ? 1000 : (int) (done * 1000 / total);
                bar.setProgress(permille);
                percent.setText(permille / 10 + " %");
                long left = speed > 0 ? (total - done) / speed : 0;
                status.setText(Xfer.size(done) + " de " + Xfer.size(total) + " · " + Xfer.size(speed) + "/s");
                detail.setText("Archivo " + n + " de " + files + (left > 0 ? " · faltan " + (left / 60) + " min " + (left % 60) + " s" : "") + "\n" + name);
            });
        };
    }

    private void send(List<Xfer.Item> items, String code, List<String> ips, int port, String ssid, String pass) {
        working("ENVIANDO");
        busy = true;
        final int my = session;
        Keep.start(this);
        new Thread(() -> {
            try {
                SocketFactory f = SocketFactory.getDefault();
                if (!ssid.isEmpty()) {
                    ui.post(() -> { if (my == session) status.setText("Conectando con el teléfono nuevo… Si Android pregunta, acepta."); });
                    f = Net.join(this, ssid, pass);
                }
                if (my != session) return;
                try (Socket s = Net.connect(this, f, ips, port)) {
                    if (my != session) return;
                    socket = s;
                    s.setSoTimeout(60000);
                    Wire w = Wire.client(s.getInputStream(), s.getOutputStream(), code);
                    ui.post(() -> { if (my == session) status.setText("Comparando lo que ya tiene…"); });
                    Xfer.Result r = Xfer.send(w, items, progress(my));
                    ui.post(() -> { if (my == session) finished("¡LISTO!", "Enviados: " + r.sent + "\nYa estaban: " + r.skipped + "\nCon error: " + r.failed, null); });
                }
            } catch (Exception e) {
                ui.post(() -> {
                    if (my == session) finished("SE DETUVO", e.getMessage() + "\n\nEn el teléfono nuevo aparece otra vez el código: vuelve a enviar y continúa donde quedó.", null);
                });
            }
        }).start();
    }

    // ---------- recibir ----------

    private void askReceive() {
        storage(() -> need(new String[]{Manifest.permission.WRITE_CONTACTS, Manifest.permission.READ_CONTACTS,
                Manifest.permission.WRITE_CALL_LOG, Manifest.permission.READ_CALL_LOG,
                Manifest.permission.WRITE_CALENDAR, Manifest.permission.READ_CALENDAR}, this::howToConnect));
    }

    private void howToConnect() {
        begin("RECIBIR", this::home);
        text("¿Cómo conectamos los teléfonos?", 16, DIM);
        button("⚡ Sin router (Wi-Fi Direct)\nRecomendado", true, () -> {
            String fine = Manifest.permission.ACCESS_FINE_LOCATION, coarse = Manifest.permission.ACCESS_COARSE_LOCATION;
            need(Build.VERSION.SDK_INT >= 33 ? new String[]{"android.permission.NEARBY_WIFI_DEVICES", fine, coarse}
                    : new String[]{fine, coarse}, this::startGroup);
        });
        button("Los dos en el mismo Wi-Fi", false, () -> {
            if (Net.addresses().isEmpty()) toast("Conecta este teléfono al Wi-Fi primero");
            else listen("", "");
        });
    }

    /** Comprueba lo que Android exige antes de crear la red y dice exactamente qué falta. */
    private void startGroup() {
        boolean modern = Build.VERSION.SDK_INT >= 33;
        if (!has(modern ? "android.permission.NEARBY_WIFI_DEVICES" : Manifest.permission.ACCESS_FINE_LOCATION)) {
            toast(modern ? "Permite «Dispositivos cercanos» en Permisos" : "Permite la ubicación precisa en Permisos");
            open(new Intent("android.settings.APPLICATION_DETAILS_SETTINGS", Uri.parse("package:" + getPackageName())));
            return;
        }
        WifiManager w = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (w != null && !w.isWifiEnabled()) {
            toast("Enciende el Wi-Fi y vuelve a tocar el botón");
            open(new Intent("android.settings.WIFI_SETTINGS"));
            return;
        }
        LocationManager l = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (!modern && l != null && !l.isProviderEnabled(LocationManager.GPS_PROVIDER)
                && !l.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
            toast("Enciende la ubicación y vuelve a tocar el botón");
            open(new Intent("android.settings.LOCATION_SOURCE_SETTINGS"));
            return;
        }
        begin("CREANDO LA RED", () -> { closeAll(); howToConnect(); });
        text("Un momento…", 16, DIM);
        add(new ProgressBar(this), 12);
        final int my = session;
        Net.createGroup(this, new Net.Group() {
            @Override public void ready(String ssid, String pass) { if (my == session) listen(ssid, pass); }
            @Override public void failed(String why) {
                if (my != session) return;
                Net.leave(Main.this); howToConnect(); toast(why);
            }
        });
    }

    private void open(Intent i) {
        try { startActivity(i); } catch (Exception e) { toast("Ábrelo desde Ajustes"); }
    }

    private void listen(String ssid, String pass) {
        final String code = Wire.newCode();
        try {
            server = new ServerSocket();
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(PORT));
        } catch (IOException e) { toast("No se pudo abrir la conexión: " + e.getMessage()); home(); return; }
        List<String> ips = ssid.isEmpty() ? Net.addresses() : Collections.singletonList("192.168.49.1");
        final int my = session;
        showCode(code, ssid, pass, ips, "Esperando al teléfono viejo…");
        new Thread(() -> serve(server, code, my, notice -> showCode(code, ssid, pass, ips, notice))).start();
    }

    interface Again { void show(String notice); }

    private void showCode(String code, String ssid, String pass, List<String> ips, String notice) {
        begin("ESCANEA CON EL VIEJO", () -> { closeAll(); home(); });
        busy = true;
        status = text(notice, 17, CYAN);
        try {
            String qr = "ITX1|" + code + "|" + PORT + "|" + join(ips) + "|" + b64(ssid) + "|" + b64(pass);
            ImageView img = new ImageView(this);
            int w = Math.min(dp(300), getResources().getDisplayMetrics().widthPixels - dp(64));
            img.setImageBitmap(Qr.draw(qr, w));
            GradientDrawable white = round(0xffffffff);
            img.setBackground(white);
            img.setPadding(dp(8), dp(8), dp(8), dp(8));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w + dp(16), w + dp(16));
            p.gravity = Gravity.CENTER_HORIZONTAL;
            p.topMargin = dp(8);
            page.addView(img, p);
        } catch (Exception e) { text("No se pudo dibujar el código; usa los datos de abajo.", 15, DIM); }
        TextView data = text((ssid.isEmpty() ? "" : "Red: " + ssid + "\nClave: " + pass + "\n") + "Dirección: " + join(ips)
                + "\nCódigo: " + code.substring(0, 4) + " " + code.substring(4, 8) + " " + code.substring(8), 15, TEXT);
        data.setTextIsSelectable(true);
        button("Cancelar", false, () -> { closeAll(); home(); });
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private static String join(List<String> l) {
        StringBuilder b = new StringBuilder();
        for (String s : l) b.append(b.length() == 0 ? "" : ",").append(s);
        return b.toString();
    }

    private static String b64(String s) {
        return android.util.Base64.encodeToString(s.getBytes(java.nio.charset.Charset.forName("UTF-8")), android.util.Base64.NO_WRAP);
    }

    private Xfer.Store store() {
        final File root = Environment.getExternalStorageDirectory();
        return new Xfer.Store() {
            @Override public File target(char type, String path) {
                if (type == Xfer.FILE) {
                    String p = Scan.place(path, Build.VERSION.SDK_INT);
                    String low = p.toLowerCase(Locale.ROOT);
                    return low.startsWith("android/data/") || low.startsWith("android/obb/") ? null : new File(root, p);
                }
                if (type == Xfer.APP) return new File(root, "Download/IsaCell Transfer/Apps/" + path);
                if (type == Xfer.CONTACTS || type == Xfer.CALLS || type == Xfer.CALENDAR) return new File(getCacheDir(), "recibido-" + type + ".json");
                return null;
            }
            @Override public long free() { return new StatFs(root.getPath()).getAvailableBytes(); }
            @Override public void saved(char type, File f) {
                // para que aparezcan en la galería aunque luego se corte
                if (type != Xfer.FILE || f.getPath().contains("com.whatsapp")) return;
                media.add(f.getPath());
                if (media.size() >= 200) scanMedia();
            }
        };
    }

    private final List<String> media = Collections.synchronizedList(new ArrayList<>());

    private void scanMedia() {
        String[] paths;
        synchronized (media) { paths = media.toArray(new String[0]); media.clear(); }
        if (paths.length > 0) MediaScannerConnection.scanFile(getApplicationContext(), paths, null, null);
    }

    private void serve(ServerSocket ss, String code, final int my, final Again again) {
        while (!ss.isClosed() && my == session) {
            final boolean[] started = {false};
            boolean known = false;
            try (Socket s = ss.accept()) {
                socket = s;
                s.setSoTimeout(60000);
                Wire w = Wire.server(s.getInputStream(), s.getOutputStream(), code);
                known = true;
                Xfer.Progress p = progress(my);
                Xfer.Result r = Xfer.receive(w, store(), (done, total, n, files, name) -> {
                    if (!started[0]) {
                        started[0] = true;
                        ui.post(() -> { if (my == session) working("RECIBIENDO"); });
                        Keep.start(this);
                    }
                    p.at(done, total, n, files, name);
                });
                // esperar a que el viejo lea el resultado antes de cerrar la red
                try { s.setSoTimeout(5000); s.getInputStream().read(); } catch (IOException ignored) { }
                if (my == session) imported(r, my);
                return;
            } catch (Exception e) {
                if (ss.isClosed() || my != session) return;
                scanMedia();
                if (!known) continue;   // alguien sin el código: se ignora
                final String why = started[0] || e.getMessage() == null ? "Se cortó. Vuelve a enviar desde el viejo y continúa."
                        : "No se pudo recibir: " + e.getMessage();
                ui.post(() -> { if (my == session) again.show(why); });
            }
        }
    }

    private void imported(Xfer.Result r, int my) {
        ui.post(() -> { if (my == session) status.setText("Guardando contactos y calendario…"); });
        StringBuilder msg = new StringBuilder("Archivos recibidos: " + r.sent + "\nYa estaban: " + r.skipped + "\nCon error: " + r.failed);
        for (Xfer.Item i : r.received) {
            try {
                if (i.type == Xfer.CONTACTS) msg.append("\nContactos agregados: ").append(Data.importContacts(this, i.file));
                else if (i.type == Xfer.CALLS) msg.append("\nLlamadas agregadas: ").append(Data.importCalls(this, i.file));
                else if (i.type == Xfer.CALENDAR) msg.append("\nEventos agregados: ").append(Data.importCalendar(this, i.file));
            } catch (Exception e) {
                msg.append("\nNo se pudieron guardar ").append(i.type == Xfer.CONTACTS ? "los contactos" : i.type == Xfer.CALLS ? "las llamadas" : "los eventos");
            }
        }
        scanMedia();
        ui.post(() -> { if (my == session) finished("¡LISTO!", msg.toString(), new File(Environment.getExternalStorageDirectory(), "Download/IsaCell Transfer/Apps")); });
    }

    private void finished(String title, String message, File apps) {
        closeAll();
        begin(title, this::home);
        text(message, 17, TEXT);
        if (apps != null && apps.isDirectory() && apps.list() != null && apps.list().length > 0)
            button("Instalar las apps recibidas", true, () -> appList(apps));
        button("Inicio", false, this::home);
    }

    private void appList(File dir) {
        begin("APPS RECIBIDAS", this::home);
        text("Toca cada una para instalarla. Android pedirá confirmar.", 15, DIM);
        if (Build.VERSION.SDK_INT >= 26) try {
            if (!(Boolean) PackageManager.class.getMethod("canRequestPackageInstalls").invoke(getPackageManager()))
                button("Primero: permitir instalar apps", true, () -> startActivity(
                        new Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES", Uri.parse("package:" + getPackageName()))));
        } catch (Exception e) { /* el sistema preguntará */ }
        File[] list = dir.listFiles();
        if (list == null) return;
        Arrays.sort(list);
        for (File app : list) {
            File base = new File(app, "base.apk");
            if (!base.isFile()) continue;
            android.content.pm.PackageInfo info = getPackageManager().getPackageArchiveInfo(base.getPath(), 0);
            String name = app.getName();
            if (info != null) {
                info.applicationInfo.sourceDir = info.applicationInfo.publicSourceDir = base.getPath();
                name = String.valueOf(info.applicationInfo.loadLabel(getPackageManager()));
            }
            boolean there;
            try { getPackageManager().getPackageInfo(app.getName(), 0); there = true; }
            catch (PackageManager.NameNotFoundException e) { there = false; }
            button((there ? "✓ " : "") + name, false, () -> install(app));
        }
    }

    private void install(File app) {
        toast("Preparando…");
        new Thread(() -> {
            PackageInstaller installer = getPackageManager().getPackageInstaller();
            int id = -1;
            try {
                id = installer.createSession(new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL));
                try (PackageInstaller.Session s = installer.openSession(id)) {
                    File[] parts = app.listFiles();
                    if (parts == null) throw new IOException("vacía");
                    byte[] buf = new byte[64 * 1024];
                    for (File f : parts) {
                        if (!f.getName().endsWith(".apk")) continue;
                        try (InputStream in = new FileInputStream(f); OutputStream out = s.openWrite(f.getName(), 0, f.length())) {
                            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                            s.fsync(out);
                        }
                    }
                    int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? 0x02000000 : 0);
                    s.commit(PendingIntent.getBroadcast(this, id, new Intent(this, Installed.class), flags).getIntentSender());
                }
            } catch (Exception e) {
                if (id >= 0) try { installer.abandonSession(id); } catch (Exception ignored) { }
                ui.post(() -> toast("No se pudo instalar: " + e.getMessage()));
            }
        }).start();
    }

    // ---------- cierre ----------

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private void stopCamera() { if (camera != null) { camera.release(); camera = null; } }

    private void closeAll() {
        session++;
        busy = false;
        try { if (server != null) server.close(); } catch (IOException ignored) { }
        try { if (socket != null) socket.close(); } catch (IOException ignored) { }
        Net.leave(this);
        Keep.stop(this);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override public void onBackPressed() {
        if (busy) {
            new AlertDialog.Builder(this).setMessage("¿Detener la copia?")
                    .setPositiveButton("Detener", (d, w) -> { closeAll(); home(); }).setNegativeButton("Seguir", null).show();
        } else if (back != null) back.run();
        else super.onBackPressed();
    }

    @Override protected void onPause() {
        super.onPause();
        if (camera != null) { stopCamera(); if (back != null) back.run(); }
    }

    @Override protected void onDestroy() {
        closeAll();
        super.onDestroy();
    }
}
