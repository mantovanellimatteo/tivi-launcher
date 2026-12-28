package dev.luma.tv;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.util.Arrays;

/** What versions up to 1.1 left behind for the phone remote, voice, Claude, Christmas, the photo wallpapers and House
 *  Control: their settings, and with them the keys they kept (Claude's, the remote's and the debugging one). */
final class Retired {
    private Retired() {}
    private static final String[] KEYS = {"wallpaper", "name", "ambient", "tivi_default", "migrated_wallpaper", "temp_unit", "scene_app_packages", "update_skip"};
    private static final String[] FAMILIES = {"remote", "voice_", "claude_", "christmas_", "holiday_"};
    private static final String[] FILES = {"adb-key", "adb-key.pub", "remote-tls.p12"};

    static void clean(Context c, SharedPreferences prefs) {
        if (prefs.getInt("cleaned", 0) >= 1) return;
        SharedPreferences.Editor e = prefs.edit();
        for (String key : prefs.getAll().keySet()) {
            boolean old = Arrays.asList(KEYS).contains(key);
            for (String family : FAMILIES) old |= key.startsWith(family);
            if (old) e.remove(key);
        }
        e.putInt("cleaned", 1).apply();
        for (String name : FILES) new File(c.getFilesDir(), name).delete();
    }
}
