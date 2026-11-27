package com.doppelganger.clone;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Doppelganger v1 — a clone manager for Android apps.
 *
 * Lists every launchable installed app, lets the user create a clone profile
 * for any of them, and offers Launch / App info / Export APK / Rename /
 * Delete per clone. Clone profiles are persisted as JSON in clones.json.
 *
 * Honest limit (also shown in the About dialog): this is a clone manager,
 * not a true second isolated instance of an app. Running a parallel second
 * instance with separate data needs a virtualization engine or a work
 * profile, which a regular app cannot do on a non-rooted phone.
 */
public class MainActivity extends Activity implements AppListAdapter.Actions {
    private ListView listView;
    private TextView statsText;
    private EditText searchBox;

    private final List<AppEntry> allApps = new ArrayList<>();
    private final List<CloneRecord> clones = new ArrayList<>();
    private final Map<String, Drawable> icons = new HashMap<>();
    private CloneStore store;
    private String query = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        store = new CloneStore(this);
        clones.addAll(store.load());

        listView = findViewById(R.id.app_list);
        statsText = findViewById(R.id.stats_text);
        searchBox = findViewById(R.id.search_box);

        Button aboutButton = findViewById(R.id.about_button);
        aboutButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showAbout();
            }
        });

        searchBox.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                query = s.toString().trim().toLowerCase(Locale.US);
                refreshList();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                Object item = listView.getAdapter().getItem(position);
                if (item instanceof CloneRecord) {
                    showCloneActions((CloneRecord) item);
                }
            }
        });

        refreshList();
        loadAppsInBackground();
    }

    // ---------- app loading ----------

    private void loadAppsInBackground() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<AppEntry> loaded = queryLaunchableApps();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        allApps.clear();
                        allApps.addAll(loaded);
                        icons.clear();
                        for (AppEntry app : loaded) {
                            if (app.icon != null) {
                                icons.put(app.packageName, app.icon);
                            }
                        }
                        refreshList();
                    }
                });
            }
        }).start();
    }

    private List<AppEntry> queryLaunchableApps() {
        List<AppEntry> out = new ArrayList<>();
        PackageManager pm = getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN);
        main.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> infos = pm.queryIntentActivities(main, 0);
        Set<String> seen = new HashSet<>();
        for (ResolveInfo info : infos) {
            ApplicationInfo ai = info.activityInfo.applicationInfo;
            String pkg = ai.packageName;
            if (!seen.add(pkg)) {
                continue; // one row per app, even with several launcher activities
            }
            String label;
            try {
                label = String.valueOf(pm.getApplicationLabel(ai));
            } catch (Exception e) {
                label = pkg;
            }
            String version = "";
            try {
                PackageInfo pi = pm.getPackageInfo(pkg, 0);
                version = pi.versionName;
            } catch (Exception ignored) {
            }
            Drawable icon = null;
            try {
                icon = ai.loadIcon(pm);
            } catch (Exception ignored) {
            }
            long size = 0;
            String sourceDir = ai.sourceDir;
            if (sourceDir != null) {
                try {
                    size = new File(sourceDir).length();
                } catch (Exception ignored) {
                }
            }
            out.add(new AppEntry(label, pkg, version, sourceDir, size, icon));
        }
        Collections.sort(out, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                return a.label.toLowerCase(Locale.US)
                        .compareTo(b.label.toLowerCase(Locale.US));
            }
        });
        return out;
    }

    // ---------- list building / refresh ----------

    private void refreshList() {
        List<Object> items = new ArrayList<>();
        List<CloneRecord> shownClones = filterClones();
        List<AppEntry> shownApps = filterApps();

        if (!shownClones.isEmpty()) {
            items.add(getString(R.string.section_clones));
            items.addAll(shownClones);
        }
        items.add(getString(R.string.section_all_apps));
        if (shownApps.isEmpty() && allApps.isEmpty()) {
            items.add(getString(R.string.loading));
        } else {
            items.addAll(shownApps);
        }

        Set<String> clonedPackages = new HashSet<>();
        for (CloneRecord c : clones) {
            clonedPackages.add(c.packageName);
        }
        AppListAdapter adapter = new AppListAdapter(this, items, icons, clonedPackages, this);
        listView.setAdapter(adapter);

        long totalApk = 0;
        for (CloneRecord c : clones) {
            totalApk += c.apkSize;
        }
        String stats = clones.size() + (clones.size() == 1 ? " clone" : " clones")
                + " (" + formatSize(totalApk) + ")"
                + "  •  " + allApps.size() + " apps";
        statsText.setText(stats);
    }

    private List<CloneRecord> filterClones() {
        if (query.isEmpty()) {
            return new ArrayList<>(clones);
        }
        List<CloneRecord> out = new ArrayList<>();
        for (CloneRecord c : clones) {
            if (c.displayName.toLowerCase(Locale.US).contains(query)
                    || c.packageName.toLowerCase(Locale.US).contains(query)) {
                out.add(c);
            }
        }
        return out;
    }

    private List<AppEntry> filterApps() {
        if (query.isEmpty()) {
            return new ArrayList<>(allApps);
        }
        List<AppEntry> out = new ArrayList<>();
        for (AppEntry app : allApps) {
            if (app.label.toLowerCase(Locale.US).contains(query)
                    || app.packageName.toLowerCase(Locale.US).contains(query)) {
                out.add(app);
            }
        }
        return out;
    }

    // ---------- clone actions (AppListAdapter.Actions) ----------

    @Override
    public void onClone(AppEntry app) {
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        CloneRecord clone = new CloneRecord(
                UUID.randomUUID().toString(),
                app.packageName,
                app.label + " (Clone)",
                today,
                app.apkSize);
        clones.add(clone);
        store.save(clones);
        refreshList();
        Toast.makeText(this, R.string.clone_created, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onLaunch(CloneRecord clone) {
        launchClone(clone);
    }

    @Override
    public void onDelete(CloneRecord clone) {
        confirmDelete(clone);
    }

    private void launchClone(CloneRecord clone) {
        Intent intent = getPackageManager().getLaunchIntentForPackage(clone.packageName);
        if (intent == null) {
            Toast.makeText(this, R.string.cannot_launch, Toast.LENGTH_SHORT).show();
            return;
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
    }

    private void showCloneActions(final CloneRecord clone) {
        final String[] items = {
                getString(R.string.action_launch),
                getString(R.string.action_app_info),
                getString(R.string.action_export_apk),
                getString(R.string.action_rename),
                getString(R.string.action_delete)
        };
        new AlertDialog.Builder(this)
                .setTitle(clone.displayName)
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        switch (which) {
                            case 0:
                                launchClone(clone);
                                break;
                            case 1:
                                showAppInfo(clone);
                                break;
                            case 2:
                                exportApk(clone);
                                break;
                            case 3:
                                showRenameDialog(clone);
                                break;
                            case 4:
                                confirmDelete(clone);
                                break;
                        }
                    }
                })
                .show();
    }

    private void showAppInfo(CloneRecord clone) {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.parse("package:" + clone.packageName));
        startActivity(intent);
    }

    private void exportApk(CloneRecord clone) {
        try {
            ApplicationInfo ai = getPackageManager()
                    .getApplicationInfo(clone.packageName, 0);
            File source = new File(ai.sourceDir);
            File dir = getExternalFilesDir("exports");
            if (dir != null && !dir.exists()) {
                dir.mkdirs();
            }
            File dest = new File(dir, clone.packageName + ".apk");
            FileInputStream in = new FileInputStream(source);
            FileOutputStream out = new FileOutputStream(dest);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            in.close();
            out.close();
            Uri uri = Uri.parse("content://" + ApkProvider.AUTHORITY + "/"
                    + clone.packageName + ".apk");
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("application/vnd.android.package-archive");
            share.putExtra(Intent.EXTRA_STREAM, uri);
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(share, getString(R.string.action_export_apk)));
            Toast.makeText(this, R.string.export_done, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            e.printStackTrace();
            Toast.makeText(this, R.string.export_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void showRenameDialog(final CloneRecord clone) {
        final EditText input = new EditText(this);
        input.setText(clone.displayName);
        input.setSelection(input.getText().length());
        new AlertDialog.Builder(this)
                .setTitle(R.string.rename_title)
                .setView(input)
                .setPositiveButton(R.string.ok, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String name = input.getText().toString().trim();
                        if (!name.isEmpty()) {
                            clone.displayName = name;
                            store.save(clones);
                            refreshList();
                            Toast.makeText(MainActivity.this,
                                    R.string.clone_renamed, Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void confirmDelete(final CloneRecord clone) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.delete_title)
                .setMessage(R.string.delete_message)
                .setPositiveButton(R.string.delete, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        clones.remove(clone);
                        store.save(clones);
                        refreshList();
                        Toast.makeText(MainActivity.this,
                                R.string.clone_deleted, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showAbout() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.about_title)
                .setMessage(R.string.about_text)
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    // ---------- helpers ----------

    public static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        } else if (bytes < 1024 * 1024) {
            return (bytes / 1024) + " KB";
        } else {
            return String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
        }
    }
}
