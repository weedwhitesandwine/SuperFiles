package io.github.weedwhitesandwine.superfiles;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * SuperFiles: a file manager for a Supernote. Sees all of the shared storage (hidden files too),
 * SD cards and whatever of the system Android lets an app read; moves, copies, renames and
 * deletes; opens notes and documents in the Supernote's own apps from wherever they are.
 */
public class Main extends Activity {
    private static final String INTERNAL = "/storage/emulated/0";
    private static final int INK = Color.BLACK, GREY = 0xFF6B6B6B, HAIR = 0xFFC8C8C8, WHITE = Color.WHITE;
    private static final String[] SORTS = {"name", "newest", "largest"};
    private static final String[] SORT_LABEL = {"Name", "Newest", "Largest"};
    private static final int PEEK = 96 * 1024;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private File dir;
    private boolean showHidden;
    private int sort;
    private final List<File> items = new ArrayList<>();
    private int hiddenCount;
    private boolean readable = true;
    /** Ticked items while choosing (null = not choosing). */
    private Set<String> picked;
    /** Items waiting to be moved or copied into another folder. */
    private List<File> clip;
    private boolean clipMove;

    private LinearLayout root;
    private TextView pathView, statusView;
    private LinearLayout placesRow, toolsRow, actionRow;
    private ListView list;
    private final Adapter adapter = new Adapter();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("superfiles", MODE_PRIVATE);
        showHidden = prefs.getBoolean("hidden", true);
        sort = prefs.getInt("sort", 0);
        File last = new File(prefs.getString("dir", INTERNAL));
        dir = last.isDirectory() ? last : new File(INTERNAL);
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!Environment.isExternalStorageManager()) showAskAccess();
        else {
            setContentView(root);
            load(dir);
        }
    }

    // ---- Screens ---------------------------------------------------------------------------

    private void showAskAccess() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setBackgroundColor(WHITE);
        v.setPadding(dp(28), dp(40), dp(28), dp(28));
        v.addView(text("SuperFiles", 30, true, INK));
        TextView t = text("SuperFiles needs access to all files to show and move them. Tap the button, then switch on \"Allow access to manage all files\" and come back.", 20, false, INK);
        t.setPadding(0, dp(16), 0, dp(24));
        v.addView(t);
        v.addView(chip("Allow access to all files", true, () -> {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                } catch (Exception e2) {
                    say("This Supernote has no screen for that. Over adb: appops set " + getPackageName() + " MANAGE_EXTERNAL_STORAGE allow");
                }
            }
        }));
        setContentView(v);
    }

    private void buildUi() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(WHITE);
        root.setPadding(dp(14), dp(12), dp(14), 0);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.addView(text("SuperFiles", 28, true, INK));
        pathView = text("", 18, true, INK);
        pathView.setPadding(0, dp(4), 0, 0);
        head.addView(pathView);
        statusView = text("", 16, false, GREY);
        statusView.setPadding(0, dp(2), 0, dp(8));
        head.addView(statusView);
        root.addView(head);

        placesRow = row();
        root.addView(scroller(placesRow));
        toolsRow = row();
        root.addView(scroller(toolsRow));
        actionRow = row();
        root.addView(scroller(actionRow));

        View rule = new View(this);
        rule.setBackgroundColor(INK);
        root.addView(rule, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2)));

        list = new ListView(this);
        list.setAdapter(adapter);
        list.setDivider(null);
        list.setSelector(android.R.color.transparent);
        list.setOnItemClickListener((p, v, i, id) -> tap(items.get(i)));
        list.setOnItemLongClickListener((p, v, i, id) -> {
            hold(items.get(i));
            return true;
        });
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
    }

    // ---- Loading ---------------------------------------------------------------------------

    private void load(File d) {
        dir = d;
        prefs.edit().putString("dir", d.getAbsolutePath()).apply();
        File[] kids = d.listFiles();
        readable = kids != null;
        List<File> all = kids == null ? new ArrayList<>() : new ArrayList<>(Arrays.asList(kids));
        hiddenCount = 0;
        items.clear();
        for (File f : all) {
            boolean hidden = f.getName().startsWith(".");
            if (hidden) hiddenCount++;
            if (hidden && !showHidden) continue;
            items.add(f);
        }
        Comparator<File> byName = (a, b) -> natural(a.getName(), b.getName());
        Comparator<File> cmp = sort == 1 ? (a, b) -> {
            int c = Long.compare(b.lastModified(), a.lastModified());
            return c != 0 ? c : byName.compare(a, b);
        } : sort == 2 ? (a, b) -> {
            int c = Long.compare(b.isDirectory() ? -1 : b.length(), a.isDirectory() ? -1 : a.length());
            return c != 0 ? c : byName.compare(a, b);
        } : byName;
        Collections.sort(items, (a, b) -> a.isDirectory() == b.isDirectory() ? cmp.compare(a, b) : a.isDirectory() ? -1 : 1);
        if (picked != null) picked.retainAll(paths(items));
        refreshBars();
        adapter.notifyDataSetChanged();
        list.setSelection(0);
    }

    private void reload() {
        int top = list.getFirstVisiblePosition();
        load(dir);
        list.setSelection(Math.min(top, Math.max(0, items.size() - 1)));
    }

    private void refreshBars() {
        pathView.setText(dir.getAbsolutePath());
        int n = items.size();
        String s = !readable ? "Android doesn't let apps look inside this folder."
                : n + (n == 1 ? " item" : " items") + (hiddenCount > 0 ? " · " + hiddenCount + " hidden" + (showHidden ? ", shown in grey" : ", not shown") : "");
        if (readable && n == 0 && hiddenCount == 0) s = "This folder is empty.";
        statusView.setText(s);

        placesRow.removeAllViews();
        for (String[] p : places()) {
            boolean on = dir.getAbsolutePath().equals(p[1]) || dir.getAbsolutePath().startsWith(p[1].equals("/") ? "\0" : p[1] + "/");
            placesRow.addView(chip(p[0], on, () -> load(new File(p[1]))));
        }

        toolsRow.removeAllViews();
        File up = dir.getParentFile();
        toolsRow.addView(chip("⬆ Up", false, up == null ? null : () -> load(up)));
        toolsRow.addView(chip(showHidden ? "Hidden: shown" : "Hidden: not shown", showHidden, () -> {
            showHidden = !showHidden;
            prefs.edit().putBoolean("hidden", showHidden).apply();
            load(dir);
        }));
        toolsRow.addView(chip("Sort: " + SORT_LABEL[sort], false, () -> {
            sort = (sort + 1) % SORTS.length;
            prefs.edit().putInt("sort", sort).apply();
            load(dir);
        }));
        toolsRow.addView(chip("New folder", false, readable ? this::newFolder : null));
        toolsRow.addView(chip(picked == null ? "Choose" : "Stop choosing", picked != null, () -> {
            picked = picked == null ? new LinkedHashSet<>() : null;
            refreshBars();
            adapter.notifyDataSetChanged();
        }));

        actionRow.removeAllViews();
        if (clip != null) {
            String what = clip.size() == 1 ? clip.get(0).getName() : clip.size() + " items";
            actionRow.addView(label((clipMove ? "Moving " : "Copying ") + what + ":"));
            actionRow.addView(chip(clipMove ? "Move here" : "Copy here", true, readable ? this::paste : null));
            actionRow.addView(chip("Cancel", false, () -> {
                clip = null;
                refreshBars();
            }));
        } else if (picked != null) {
            int k = picked.size();
            actionRow.addView(label(k == 0 ? "Tap items to choose them" : k + " chosen:"));
            if (k > 0) {
                actionRow.addView(chip("Move…", false, () -> startClip(true)));
                actionRow.addView(chip("Copy…", false, () -> startClip(false)));
                if (k == 1) actionRow.addView(chip("Rename", false, () -> rename(new File(picked.iterator().next()))));
                actionRow.addView(chip("Delete", false, this::deletePicked));
            }
            actionRow.addView(chip(k == items.size() && k > 0 ? "None" : "All", false, () -> {
                if (picked.size() == items.size()) picked.clear();
                else picked.addAll(paths(items));
                refreshBars();
                adapter.notifyDataSetChanged();
            }));
        }
        ((View) actionRow.getParent()).setVisibility(actionRow.getChildCount() > 0 ? View.VISIBLE : View.GONE);
    }

    /** Internal storage, each SD card, the plain Android "Documents" folder, and the whole system. */
    private List<String[]> places() {
        List<String[]> out = new ArrayList<>();
        out.add(new String[]{"Internal", INTERNAL});
        try {
            StorageManager sm = (StorageManager) getSystemService(Context.STORAGE_SERVICE);
            int n = 0;
            for (StorageVolume v : sm.getStorageVolumes()) {
                File d = v.getDirectory();
                if (d == null || !v.isRemovable()) continue;
                n++;
                out.add(new String[]{n == 1 ? "SD card" : "SD card " + n, d.getAbsolutePath()});
            }
        } catch (Exception ignored) {
        }
        out.add(new String[]{"Documents", INTERNAL + "/Documents"});
        out.add(new String[]{"Whole system", "/"});
        return out;
    }

    // ---- Taps ------------------------------------------------------------------------------

    private void tap(File f) {
        if (picked != null) {
            String p = f.getAbsolutePath();
            if (!picked.remove(p)) picked.add(p);
            refreshBars();
            adapter.notifyDataSetChanged();
            return;
        }
        if (f.isDirectory()) load(f);
        else if (!open(f)) showFile(f);
    }

    /** Long press: what can be done with this one item. */
    private void hold(File f) {
        List<String> names = new ArrayList<>();
        List<Runnable> acts = new ArrayList<>();
        if (!f.isDirectory() && opener(f) != null) {
            names.add("Open");
            acts.add(() -> open(f));
        }
        if (!f.isDirectory()) {
            names.add("Details" + (isText(f) ? " and text" : ""));
            acts.add(() -> showFile(f));
        }
        names.add("Move…");
        acts.add(() -> {
            clip = new ArrayList<>(Collections.singletonList(f));
            clipMove = true;
            picked = null;
            refreshBars();
            adapter.notifyDataSetChanged();
        });
        names.add("Copy…");
        acts.add(() -> {
            clip = new ArrayList<>(Collections.singletonList(f));
            clipMove = false;
            picked = null;
            refreshBars();
            adapter.notifyDataSetChanged();
        });
        names.add("Rename");
        acts.add(() -> rename(f));
        names.add("Delete");
        acts.add(() -> confirmDelete(Collections.singletonList(f)));
        names.add("Choose several");
        acts.add(() -> {
            picked = new LinkedHashSet<>();
            picked.add(f.getAbsolutePath());
            refreshBars();
            adapter.notifyDataSetChanged();
        });
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle(f.getName())
                .setItems(names.toArray(new String[0]), (d, i) -> acts.get(i).run())
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ---- Opening ---------------------------------------------------------------------------

    private static ComponentName opener(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        if (n.endsWith(".note")) return new ComponentName("com.ratta.supernote.note", "com.ratta.supernote.note.view.NoteInsidePagesActivity");
        if (n.matches(".*\\.(pdf|epub|cbz|fb2|xps|doc|docx|txt)$")) return new ComponentName("com.supernote.document", "com.supernote.document.MainActivity");
        return null;
    }

    /** Opens a note or document in the Supernote's own app. False when it isn't one, or it failed. */
    private boolean open(File f) {
        ComponentName c = opener(f);
        if (c == null) return false;
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setComponent(c);
            i.putExtra("file_path", f.getAbsolutePath());
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return true;
        } catch (Exception e) {
            say("Couldn't open it: " + e.getMessage());
            return true;
        }
    }

    private static boolean isText(File f) {
        return f.getName().toLowerCase(Locale.ROOT).matches(".*\\.(txt|md|json|xml|csv|log|ini|conf|cfg|properties|html?|js|ts|lua|py|sh|yml|yaml|stignore)$")
                || f.getName().startsWith(".") || f.length() < 64 * 1024;
    }

    /** A file's details, and its text when it has some. */
    private void showFile(File f) {
        StringBuilder sb = new StringBuilder();
        sb.append(f.getAbsolutePath()).append("\n").append(bytes(f.length())).append(" · changed ").append(when(f.lastModified()));
        if (!f.canRead()) sb.append(" · not readable");
        String body = "";
        if (f.canRead()) {
            try (FileInputStream in = new FileInputStream(f)) {
                byte[] buf = new byte[(int) Math.min(PEEK, f.length())];
                int got = 0;
                for (int n; got < buf.length && (n = in.read(buf, got, buf.length - got)) > 0; ) got += n;
                boolean binary = false;
                for (int i = 0; i < got; i++) if (buf[i] == 0) { binary = true; break; }
                body = binary ? "Not a text file (a picture, a note, an app, a database or similar), so there is no text to show."
                        : new String(buf, 0, got, StandardCharsets.UTF_8) + (got < f.length() ? "\n\n(only the first " + bytes(PEEK) + " shown)" : "");
                if (!binary && got == 0) body = "(empty)";
            } catch (Exception e) {
                body = "This file can't be read: " + e.getMessage();
            }
        }
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setPadding(dp(20), dp(10), dp(20), dp(10));
        v.addView(text(sb.toString(), 16, false, GREY));
        TextView t = text(body, 16, false, INK);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextIsSelectable(true);
        t.setPadding(0, dp(12), 0, 0);
        v.addView(t);
        ScrollView sv = new ScrollView(this);
        sv.addView(v);
        AlertDialog.Builder b = new AlertDialog.Builder(this, android.R.style.Theme_Material_Light_NoActionBar)
                .setTitle(f.getName()).setView(sv).setPositiveButton("Close", null);
        if (opener(f) != null) b.setNeutralButton("Open", (d, w) -> open(f));
        b.show();
    }

    // ---- Changing things -------------------------------------------------------------------

    private void startClip(boolean move) {
        clip = new ArrayList<>();
        for (String p : picked) clip.add(new File(p));
        clipMove = move;
        picked = null;
        refreshBars();
        adapter.notifyDataSetChanged();
        say("Now open the folder it should go to and tap " + (move ? "Move here" : "Copy here") + ".");
    }

    private void paste() {
        List<File> what = new ArrayList<>(clip);
        boolean move = clipMove;
        File into = dir;
        for (File f : what) {
            if (Ops.inside(into, f) && f.isDirectory()) {
                say("A folder can't go inside itself.");
                return;
            }
        }
        work(move ? "Moving…" : "Copying…", touched -> {
            List<String> failed = new ArrayList<>();
            for (File f : what) {
                List<File> all = new ArrayList<>();
                all.add(f);
                for (File c : Ops.companions(f)) if (!what.contains(c)) all.add(c);
                for (File g : all) {
                    try {
                        if (move) Ops.move(g, into, touched);
                        else Ops.copy(g, into, touched);
                    } catch (Exception e) {
                        failed.add(g.getName() + ": " + e.getMessage());
                    }
                }
            }
            return failed;
        }, () -> clip = null);
    }

    private void newFolder() {
        ask("New folder", "", name -> work("Making the folder…", touched -> {
            File f = new File(dir, name);
            if (name.isEmpty() || name.contains("/")) return Collections.singletonList("that name can't be used");
            if (f.exists()) return Collections.singletonList("there is already something called " + name + " here");
            if (!f.mkdir()) return Collections.singletonList("the Supernote refused to make it");
            touched.add(f.getAbsolutePath());
            return Collections.emptyList();
        }, null));
    }

    private void rename(File f) {
        ask("Rename", f.getName(), name -> {
            if (name.equals(f.getName())) return;
            work("Renaming…", touched -> {
                try {
                    Ops.rename(f, name, touched);
                    return Collections.emptyList();
                } catch (Exception e) {
                    return Collections.singletonList(e.getMessage());
                }
            }, () -> picked = null);
        });
    }

    private void deletePicked() {
        List<File> fs = new ArrayList<>();
        for (String p : picked) fs.add(new File(p));
        confirmDelete(fs);
    }

    private void confirmDelete(List<File> fs) {
        String what = fs.size() == 1 ? "\"" + fs.get(0).getName() + "\"" + (fs.get(0).isDirectory() ? " and everything in it" : "") : fs.size() + " items (and everything in any folder among them)";
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("Delete for good?")
                .setMessage("Delete " + what + "? There is no bin: this can't be undone.")
                .setNegativeButton("Keep", null)
                .setPositiveButton("Delete", (d, w) -> work("Deleting…", touched -> {
                    List<String> failed = new ArrayList<>();
                    for (File f : fs) {
                        try {
                            touched.add(f.getAbsolutePath());
                            Ops.deleteAll(f);
                        } catch (Exception e) {
                            failed.add(f.getName() + ": " + e.getMessage());
                        }
                    }
                    return failed;
                }, () -> picked = null))
                .show();
    }

    interface Job {
        List<String> run(List<String> touched);
    }

    interface Named {
        void got(String name);
    }

    /** Runs a change off the screen's thread with a "working" note, then reloads and reports failures. */
    private void work(String title, Job job, Runnable after) {
        AlertDialog busy = new AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert).setMessage(title).setCancelable(false).show();
        new Thread(() -> {
            List<String> touched = new ArrayList<>();
            List<String> failed;
            try {
                failed = job.run(touched);
            } catch (Exception e) {
                failed = Collections.singletonList(String.valueOf(e.getMessage()));
            }
            // tell Android (and the Supernote's own file manager) what changed
            if (!touched.isEmpty()) MediaScannerConnection.scanFile(getApplicationContext(), touched.toArray(new String[0]), null, null);
            List<String> f = failed;
            ui.post(() -> {
                busy.dismiss();
                if (after != null) after.run();
                reload();
                if (!f.isEmpty()) {
                    new AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
                            .setTitle("Not everything worked")
                            .setMessage(TextUtils.join("\n", f))
                            .setPositiveButton("OK", null).show();
                }
            });
        }).start();
    }

    private void ask(String title, String start, Named done) {
        EditText e = new EditText(this);
        e.setText(start);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        e.setTextColor(INK);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        int dot = start.lastIndexOf('.');
        e.setSelection(0, dot > 0 ? dot : start.length());
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(e, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle(title).setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("OK", (d, w) -> done.got(e.getText().toString().trim()))
                .show();
        e.requestFocus();
    }

    @Override
    public void onBackPressed() {
        if (picked != null) {
            picked = null;
            refreshBars();
            adapter.notifyDataSetChanged();
            return;
        }
        File up = dir.getParentFile();
        if (up != null && !dir.getAbsolutePath().equals(INTERNAL)) load(up);
        else super.onBackPressed();
    }

    // ---- The list --------------------------------------------------------------------------

    private class Adapter extends BaseAdapter {
        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int i) { return items.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int i, View old, ViewGroup parent) {
            LinearLayout row = old instanceof LinearLayout ? (LinearLayout) old : makeRow();
            File f = items.get(i);
            boolean dirF = f.isDirectory(), hidden = f.getName().startsWith(".");
            boolean ticked = picked != null && picked.contains(f.getAbsolutePath());
            boolean inClip = clip != null && clip.contains(f);
            TextView glyph = (TextView) row.getChildAt(0);
            LinearLayout texts = (LinearLayout) row.getChildAt(1);
            TextView name = (TextView) texts.getChildAt(0), sub = (TextView) texts.getChildAt(1);
            glyph.setText(picked != null ? (ticked ? "☑" : "☐") : glyphFor(f));
            int color = hidden ? GREY : INK;
            glyph.setTextColor(color);
            name.setText(f.getName());
            name.setTextColor(color);
            name.setTypeface(null, (dirF ? Typeface.BOLD : Typeface.NORMAL) | (hidden ? Typeface.ITALIC : 0));
            List<String> bits = new ArrayList<>();
            if (dirF) {
                String[] k = f.list();
                bits.add(k == null ? "folder · can't be opened" : k.length + (k.length == 1 ? " item" : " items"));
            } else bits.add(bytes(f.length()));
            bits.add(when(f.lastModified()));
            if (inClip) bits.add(clipMove ? "being moved" : "being copied");
            sub.setText(TextUtils.join(" · ", bits));
            row.setBackgroundColor(ticked ? 0xFFE6E6E6 : WHITE);
            return row;
        }

        private LinearLayout makeRow() {
            LinearLayout r = new LinearLayout(Main.this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setMinimumHeight(dp(66));
            r.setPadding(dp(4), dp(6), dp(4), dp(6));
            TextView g = text("", 24, false, INK);
            g.setGravity(Gravity.CENTER);
            r.addView(g, new LinearLayout.LayoutParams(dp(48), ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout t = new LinearLayout(Main.this);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setPadding(dp(8), 0, 0, 0);
            TextView n = text("", 19, false, INK);
            n.setSingleLine(true);
            n.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            TextView s = text("", 15, false, GREY);
            s.setSingleLine(true);
            t.addView(n);
            t.addView(s);
            r.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            return r;
        }
    }

    private static String glyphFor(File f) {
        if (f.isDirectory()) return "📁";
        String n = f.getName().toLowerCase(Locale.ROOT);
        if (n.endsWith(".note")) return "✎";
        if (n.endsWith(".pdf")) return "📕";
        if (n.endsWith(".epub")) return "📗";
        return "📄";
    }

    // ---- Small helpers ---------------------------------------------------------------------

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private TextView text(String s, float sp, boolean bold, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        return t;
    }

    private TextView label(String s) {
        TextView t = text(s, 17, true, INK);
        t.setPadding(dp(2), 0, dp(10), 0);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setMinHeight(dp(44));
        return t;
    }

    /** A rounded button; a null action draws it greyed out. */
    private TextView chip(String s, boolean on, Runnable act) {
        TextView t = text(s, 17, true, act == null ? 0xFFB0B0B0 : on ? WHITE : INK);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(10));
        g.setStroke(dp(2), act == null ? 0xFFB0B0B0 : INK);
        g.setColor(on && act != null ? INK : WHITE);
        t.setBackground(g);
        t.setPadding(dp(14), dp(9), dp(14), dp(9));
        if (act != null) t.setOnClickListener(v -> act.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, dp(8), dp(8));
        t.setLayoutParams(lp);
        return t;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        // top, not centred: centring with the buttons' bottom margin pushed them half a margin up, out of sight
        r.setPadding(0, dp(2), 0, 0);
        return r;
    }

    private HorizontalScrollView scroller(View v) {
        HorizontalScrollView h = new HorizontalScrollView(this);
        h.setHorizontalScrollBarEnabled(false);
        h.addView(v);
        return h;
    }

    private void say(String s) {
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert).setMessage(s).setPositiveButton("OK", null).show();
    }

    private static Set<String> paths(List<File> fs) {
        Set<String> out = new LinkedHashSet<>();
        for (File f : fs) out.add(f.getAbsolutePath());
        return out;
    }

    static String bytes(long n) {
        if (n < 1024) return n + " B";
        String[] u = {"KB", "MB", "GB", "TB"};
        double v = n / 1024.0;
        int i = 0;
        while (v >= 1024 && i < u.length - 1) {
            v /= 1024;
            i++;
        }
        return (v < 10 ? String.format(Locale.ROOT, "%.1f", v) : String.valueOf(Math.round(v))) + " " + u[i];
    }

    private static String when(long ms) {
        return ms <= 0 ? "" : new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(new Date(ms));
    }

    /** Name order with numbers compared as numbers ("2" before "10"), ignoring case. */
    static int natural(String a, String b) {
        int i = 0, j = 0;
        while (i < a.length() && j < b.length()) {
            char x = a.charAt(i), y = b.charAt(j);
            if (Character.isDigit(x) && Character.isDigit(y)) {
                int si = i, sj = j;
                while (i < a.length() && Character.isDigit(a.charAt(i))) i++;
                while (j < b.length() && Character.isDigit(b.charAt(j))) j++;
                String na = a.substring(si, i).replaceFirst("^0+(?=.)", ""), nb = b.substring(sj, j).replaceFirst("^0+(?=.)", "");
                int c = na.length() != nb.length() ? Integer.compare(na.length(), nb.length()) : na.compareTo(nb);
                if (c != 0) return c;
            } else {
                int c = Character.compare(Character.toLowerCase(x), Character.toLowerCase(y));
                if (c != 0) return c;
                i++;
                j++;
            }
        }
        return Integer.compare(a.length() - i, b.length() - j);
    }
}
