package com.winlator.cmod.session;

import android.content.Context;
import android.content.SharedPreferences;

import com.winlator.cmod.container.Shortcut;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Playtime belongs to a library record. The legacy name-based preferences remain intact. */
public final class RecordPlaytime {
    private static final String TIME = "_playtime";
    private static final String COUNT = "_play_count";
    private static final String LAST = "_last_played";
    private static final String OWNER = "legacy-owner:";
    private static final Object LOCK = new Object();
    public static final Stats EMPTY = new Stats(0, 0, 0);

    public static final class Stats {
        public final long millis;
        public final int launches;
        public final long lastPlayed;

        Stats(long millis, int launches, long lastPlayed) {
            this.millis = millis;
            this.launches = launches;
            this.lastPlayed = lastPlayed;
        }

        Stats plus(Stats next) {
            return new Stats(millis + next.millis, launches + next.launches, Math.max(lastPlayed, next.lastPlayed));
        }
    }

    static final class LegacyRecord {
        final String id;
        final String location;
        final String fileName;
        final String displayName;

        LegacyRecord(String id, String location, String fileName, String displayName) {
            this.id = id;
            this.location = location;
            this.fileName = fileName;
            this.displayName = displayName;
        }
    }

    private RecordPlaytime() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("playtime_by_record", Context.MODE_PRIVATE);
    }

    private static boolean contains(SharedPreferences prefs, String key) {
        return prefs.contains(key + TIME) || prefs.contains(key + COUNT) || prefs.contains(key + LAST);
    }

    static Stats read(SharedPreferences prefs, String key) {
        return new Stats(prefs.getLong(key + TIME, 0), prefs.getInt(key + COUNT, 0), prefs.getLong(key + LAST, 0));
    }

    private static void write(SharedPreferences.Editor editor, String key, Stats stats) {
        editor.putLong(key + TIME, stats.millis).putInt(key + COUNT, stats.launches)
                .putLong(key + LAST, stats.lastPlayed);
    }

    public static Stats read(Context context, Shortcut shortcut) {
        String id = shortcut.getRecordId();
        return id.isEmpty() ? EMPTY : read(prefs(context), id);
    }

    static void add(Context context, String id, Stats change) {
        if (id.isEmpty()) return;
        synchronized (LOCK) {
            add(prefs(context), id, change);
        }
    }

    static void add(SharedPreferences prefs, String id, Stats change) {
        SharedPreferences.Editor editor = prefs.edit();
        write(editor, id, read(prefs, id).plus(change));
        editor.apply();
    }

    /** Called with the complete library, never with a filtered list or just the current container. */
    public static void migrate(Context context, List<Shortcut> shortcuts) {
        SharedPreferences legacy = context.getSharedPreferences("playtime_stats", Context.MODE_PRIVATE);
        if (legacy.getAll().isEmpty()) return;
        synchronized (LOCK) {
            List<LegacyRecord> files = new ArrayList<>();
            for (Shortcut shortcut : shortcuts) {
                if ("1".equals(shortcut.getExtra(Shortcut.CREATED_AS_COPY))) continue;
                files.add(new LegacyRecord(shortcut.getRecordId(), shortcut.libraryRecordLocation(),
                        shortcut.name, shortcut.desktopName));
            }
            migrate(legacy, prefs(context), context.getSharedPreferences("playtime_legacy_backup", Context.MODE_PRIVATE), files);
        }
    }

    static void migrate(SharedPreferences legacy, SharedPreferences records, SharedPreferences backup,
                        List<LegacyRecord> shortcuts) {
        Map<String, List<LegacyRecord>> candidates = new LinkedHashMap<>();
        for (LegacyRecord shortcut : shortcuts) {
            Set<String> names = new LinkedHashSet<>();
            names.add(shortcut.fileName);
            names.add(shortcut.displayName);
            for (String name : names) {
                if (name != null && !name.isEmpty() && contains(legacy, name) && !records.contains(OWNER + name)) {
                    candidates.computeIfAbsent(name, ignored -> new ArrayList<>()).add(shortcut);
                }
            }
        }
        if (candidates.isEmpty()) return;

        SharedPreferences.Editor backupEditor = backup.edit();
        SharedPreferences.Editor editor = records.edit();
        Map<String, Stats> migrated = new LinkedHashMap<>();
        for (Map.Entry<String, List<LegacyRecord>> entry : candidates.entrySet()) {
            String name = entry.getKey();
            List<LegacyRecord> matches = entry.getValue();
            if (matches.size() != 1) {
                editor.putString(OWNER + name, "ambiguous");
                continue;
            }
            LegacyRecord shortcut = matches.get(0);
            String location = shortcut.location;
            String id = shortcut.id;
            if (id.isEmpty() || location == null) continue;

            Stats stats;
            try {
                stats = read(legacy, name);
            } catch (ClassCastException ignored) {
                continue;
            }
            if (!contains(backup, name)) write(backupEditor, name, stats);
            editor.putString(OWNER + name, id + "|" + location);
            if (!contains(records, id)) migrated.merge(id, stats, Stats::plus);
        }
        if (!backupEditor.commit()) return;
        for (Map.Entry<String, Stats> entry : migrated.entrySet()) write(editor, entry.getKey(), entry.getValue());
        editor.commit();
    }
}
