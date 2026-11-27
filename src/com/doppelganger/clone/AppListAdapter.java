package com.doppelganger.clone;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One ListView with three row types: section header, clone row, app row.
 * Items are Strings (headers), CloneRecords, or AppEntries, in display order.
 */
public class AppListAdapter extends BaseAdapter {
    public static final int TYPE_HEADER = 0;
    public static final int TYPE_CLONE = 1;
    public static final int TYPE_APP = 2;

    public interface Actions {
        void onClone(AppEntry app);
        void onLaunch(CloneRecord clone);
        void onDelete(CloneRecord clone);
    }

    private final Context context;
    private final PackageManager pm;
    private final List<Object> items;
    private final Map<String, Drawable> icons;
    private final Set<String> clonedPackages;
    private final Actions actions;

    public AppListAdapter(Context context, List<Object> items,
                          Map<String, Drawable> icons, Set<String> clonedPackages,
                          Actions actions) {
        this.context = context;
        this.pm = context.getPackageManager();
        this.items = items;
        this.icons = icons;
        this.clonedPackages = clonedPackages;
        this.actions = actions;
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public Object getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public int getViewTypeCount() {
        return 3;
    }

    @Override
    public int getItemViewType(int position) {
        Object item = items.get(position);
        if (item instanceof String) {
            return TYPE_HEADER;
        } else if (item instanceof CloneRecord) {
            return TYPE_CLONE;
        } else {
            return TYPE_APP;
        }
    }

    @Override
    public boolean isEnabled(int position) {
        // Headers are not clickable; rows are (MainActivity handles clicks).
        return getItemViewType(position) != TYPE_HEADER;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        int type = getItemViewType(position);
        LayoutInflater inflater = LayoutInflater.from(context);
        if (type == TYPE_HEADER) {
            View v = convertView;
            if (v == null) {
                v = inflater.inflate(R.layout.row_header, parent, false);
            }
            TextView header = v.findViewById(R.id.header_text);
            header.setText((String) items.get(position));
            return v;
        }
        if (type == TYPE_CLONE) {
            View v = convertView;
            if (v == null) {
                v = inflater.inflate(R.layout.row_clone, parent, false);
            }
            final CloneRecord clone = (CloneRecord) items.get(position);
            ImageView icon = v.findViewById(R.id.clone_icon);
            Drawable d = icons.get(clone.packageName);
            if (d == null) {
                try {
                    d = pm.getApplicationIcon(clone.packageName);
                } catch (Exception ignored) {
                }
            }
            if (d != null) {
                icon.setImageDrawable(d);
            }
            TextView name = v.findViewById(R.id.clone_name);
            name.setText(clone.displayName);
            TextView pkg = v.findViewById(R.id.clone_package);
            pkg.setText(clone.packageName + "  •  " + clone.created
                    + "  •  " + MainActivity.formatSize(clone.apkSize));
            Button launch = v.findViewById(R.id.launch_button);
            launch.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    actions.onLaunch(clone);
                }
            });
            Button delete = v.findViewById(R.id.delete_button);
            delete.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    actions.onDelete(clone);
                }
            });
            return v;
        }
        // TYPE_APP
        View v = convertView;
        if (v == null) {
            v = inflater.inflate(R.layout.row_app, parent, false);
        }
        final AppEntry app = (AppEntry) items.get(position);
        ImageView icon = v.findViewById(R.id.app_icon);
        if (app.icon != null) {
            icon.setImageDrawable(app.icon);
        }
        TextView name = v.findViewById(R.id.app_name);
        name.setText(app.label);
        TextView pkg = v.findViewById(R.id.app_package);
        String version = app.versionName == null ? "" : "  •  v" + app.versionName;
        pkg.setText(app.packageName + version);
        Button cloneBtn = v.findViewById(R.id.clone_button);
        boolean alreadyCloned = clonedPackages.contains(app.packageName);
        cloneBtn.setText(alreadyCloned
                ? context.getString(R.string.cloned)
                : context.getString(R.string.clone));
        cloneBtn.setEnabled(!alreadyCloned);
        cloneBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                actions.onClone(app);
            }
        });
        return v;
    }
}
