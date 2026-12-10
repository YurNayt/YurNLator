package com.winlator.cmod.session;

import android.content.SharedPreferences;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

public class RecordPlaytimeTest {
    @Test public void sameDesktopNameInTwoContainersIsNeverAssignedToOneOfThem() {
        Fixture f = new Fixture();
        f.legacy.put("Game_playtime", 500L);
        f.migrate(record("a", 1, "Game"), record("b", 2, "Game"));
        f.migrate(record("b", 2, "Game"));

        assertEquals(500L, f.legacy.get("Game_playtime"));
        assertFalse(f.records.containsKey("a_playtime"));
        assertFalse(f.records.containsKey("b_playtime"));
    }

    @Test public void sharedDisplayNameIsAmbiguousEvenWithDifferentDesktopNames() {
        Fixture f = new Fixture();
        f.legacy.put("Same title_last_played", 200L);
        f.migrate(new RecordPlaytime.LegacyRecord("a", "1|/one/A.desktop", "A", "Same title"),
                new RecordPlaytime.LegacyRecord("b", "2|/two/B.desktop", "B", "Same title"));
        assertFalse(f.records.containsKey("a_last_played"));
        assertFalse(f.records.containsKey("b_last_played"));
    }

    @Test public void newRecordsWithTheSameNameAccumulateIndependentHistory() {
        Fixture f = new Fixture();
        f.migrate(record("a", 1, "Game"), record("b", 2, "Game"));
        SharedPreferences modern = f.preferences(f.records);
        RecordPlaytime.add(modern, "a", new RecordPlaytime.Stats(1000, 1, 200));
        assertEquals(0, RecordPlaytime.read(modern, "b").millis);
        RecordPlaytime.add(modern, "b", new RecordPlaytime.Stats(2000, 1, 300));
        assertEquals(1000, RecordPlaytime.read(modern, "a").millis);
        assertEquals(2000, RecordPlaytime.read(modern, "b").millis);
    }

    @Test public void migratedHistorySurvivesRenameAndCannotBeReusedByNewShortcut() {
        Fixture f = new Fixture();
        f.legacy.put("Game_playtime", 700L);
        f.legacy.put("Game_play_count", 3);
        f.migrate(record("a", 1, "Game"));
        assertEquals(700L, f.backup.get("Game_playtime"));
        assertEquals(3, f.records.get("a_play_count"));
        f.records.put("a_playtime", 900L);
        f.migrate(record("a", 1, "Renamed"), record("b", 2, "Game"));
        f.migrate(record("a", 1, "Renamed"), record("b", 2, "Game"));
        assertEquals(900L, f.records.get("a_playtime"));
        assertFalse(f.records.containsKey("b_playtime"));
        assertEquals(700L, f.legacy.get("Game_playtime"));
    }

    @Test public void unsuccessfulBackupDoesNotMigrateAndExistingCountersAreKept() {
        Fixture f = new Fixture();
        f.legacy.put("Game_playtime", 500L);
        f.failBackup = true;
        f.migrate(record("a", 1, "Game"));
        assertTrue(f.records.isEmpty());
        f.failBackup = false;
        f.records.put("a_playtime", 42L);
        f.migrate(record("a", 1, "Game"));
        assertEquals(42L, f.records.get("a_playtime"));
        assertEquals(500L, f.backup.get("Game_playtime"));
    }

    private static RecordPlaytime.LegacyRecord record(String id, int container, String name) {
        return new RecordPlaytime.LegacyRecord(id, container + "|/prefix-" + container + "/" + name + ".desktop", name, name);
    }

    private static final class Fixture {
        final Map<String, Object> legacy = new HashMap<>();
        final Map<String, Object> records = new HashMap<>();
        final Map<String, Object> backup = new HashMap<>();
        boolean failBackup;

        void migrate(RecordPlaytime.LegacyRecord... shortcuts) {
            RecordPlaytime.migrate(preferences(legacy), preferences(records), preferences(backup), Arrays.asList(shortcuts));
        }

        private SharedPreferences preferences(Map<String, Object> data) {
            return (SharedPreferences) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{SharedPreferences.class}, (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "getAll": return Collections.unmodifiableMap(data);
                            case "contains": return data.containsKey(args[0]);
                            case "getString":
                            case "getLong":
                            case "getInt": return data.getOrDefault(args[0], args[1]);
                            case "edit":
                                Map<String, Object> updates = new HashMap<>();
                                return Proxy.newProxyInstance(getClass().getClassLoader(),
                                        new Class<?>[]{SharedPreferences.Editor.class}, (editor, operation, values) -> {
                                            if (operation.getName().startsWith("put")) {
                                                updates.put((String) values[0], values[1]);
                                                return editor;
                                            }
                                            if ("commit".equals(operation.getName()) || "apply".equals(operation.getName())) {
                                                if (data == backup && failBackup) return false;
                                                data.putAll(updates);
                                                return "commit".equals(operation.getName()) ? true : null;
                                            }
                                            throw new UnsupportedOperationException(operation.getName());
                                        });
                            default: throw new UnsupportedOperationException(method.getName());
                        }
                    });
        }
    }
}
