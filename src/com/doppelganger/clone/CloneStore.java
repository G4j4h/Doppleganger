package com.doppelganger.clone;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Persists clone profiles as a JSON array in internal storage (clones.json).
 * Hand-rolled JSON: zero external dependencies, only the fields we write.
 */
public class CloneStore {
    private static final String FILE_NAME = "clones.json";
    private final File file;

    public CloneStore(Context context) {
        file = new File(context.getFilesDir(), FILE_NAME);
    }

    public List<CloneRecord> load() {
        List<CloneRecord> out = new ArrayList<>();
        if (!file.exists()) {
            return out;
        }
        try {
            StringBuilder sb = new StringBuilder();
            BufferedReader r = new BufferedReader(
                    new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8));
            String line;
            while ((line = r.readLine()) != null) {
                sb.append(line);
            }
            r.close();
            String json = sb.toString().trim();
            if (json.isEmpty() || json.equals("[]")) {
                return out;
            }
            // Split top-level objects by brace depth.
            int depth = 0;
            int start = -1;
            for (int i = 0; i < json.length(); i++) {
                char c = json.charAt(i);
                if (c == '{') {
                    if (depth == 0) {
                        start = i;
                    }
                    depth++;
                } else if (c == '}') {
                    depth--;
                    if (depth == 0 && start >= 0) {
                        CloneRecord rec = parseObject(json.substring(start, i + 1));
                        if (rec != null) {
                            out.add(rec);
                        }
                        start = -1;
                    }
                }
            }
        } catch (Exception e) {
            // Corrupt file: start fresh rather than crash.
            e.printStackTrace();
        }
        return out;
    }

    public void save(List<CloneRecord> clones) {
        try {
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < clones.size(); i++) {
                CloneRecord c = clones.get(i);
                if (i > 0) {
                    sb.append(",");
                }
                sb.append("{\"id\":\"").append(esc(c.id)).append("\"")
                  .append(",\"package\":\"").append(esc(c.packageName)).append("\"")
                  .append(",\"name\":\"").append(esc(c.displayName)).append("\"")
                  .append(",\"created\":\"").append(esc(c.created)).append("\"")
                  .append(",\"apkSize\":").append(c.apkSize).append("}");
            }
            sb.append("]");
            FileOutputStream out = new FileOutputStream(file);
            out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            out.close();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static String esc(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r");
    }

    private static String unesc(String s) {
        return s.replace("\\\"", "\"").replace("\\\\", "\\")
                .replace("\\n", "\n").replace("\\r", "\r");
    }

    private static CloneRecord parseObject(String obj) {
        String id = field(obj, "id");
        String pkg = field(obj, "package");
        String name = field(obj, "name");
        String created = field(obj, "created");
        long apkSize = numberField(obj, "apkSize");
        if (id == null || pkg == null || name == null) {
            return null;
        }
        return new CloneRecord(id, pkg, name, created == null ? "" : created, apkSize);
    }

    /** Extract a "key":"value" string field (handles \" escapes). */
    private static String field(String obj, String key) {
        String needle = "\"" + key + "\":\"";
        int i = obj.indexOf(needle);
        if (i < 0) {
            return null;
        }
        int p = i + needle.length();
        StringBuilder sb = new StringBuilder();
        while (p < obj.length()) {
            char c = obj.charAt(p);
            if (c == '\\' && p + 1 < obj.length()) {
                sb.append(c).append(obj.charAt(p + 1));
                p += 2;
            } else if (c == '"') {
                break;
            } else {
                sb.append(c);
                p++;
            }
        }
        return unesc(sb.toString());
    }

    /** Extract a "key":123 number field. */
    private static long numberField(String obj, String key) {
        String needle = "\"" + key + "\":";
        int i = obj.indexOf(needle);
        if (i < 0) {
            return 0;
        }
        int p = i + needle.length();
        int end = p;
        while (end < obj.length()
                && (Character.isDigit(obj.charAt(end)) || obj.charAt(end) == '-')) {
            end++;
        }
        try {
            return Long.parseLong(obj.substring(p, end));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
