package com.winlator.cmod;

import com.winlator.cmod.ui.UiStrings;
import com.winlator.cmod.R;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.util.Log;
import android.widget.Toast;

public class ShortcutBroadcastReceiver extends BroadcastReceiver {

    private static final String LOG_TAG = "ShortcutBroadcastReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (action != null && action.equals("com.winlator.SHORTCUT_ADDED")) {
            boolean isShortcutAdded = intent.getBooleanExtra("shortcut_added", false);
            if (isShortcutAdded) {
                Log.d(LOG_TAG, "Shortcut added successfully!");
                Toast.makeText(context, UiStrings.get(R.string.l_sc_sorry_your_device_may_not_be), Toast.LENGTH_SHORT).show(); // yeah. I'm at a loss here.
            } else {
                Log.d(LOG_TAG, "Shortcut addition failed.");
                Toast.makeText(context, UiStrings.get(R.string.l_sc_failed_to_add_shortcut), Toast.LENGTH_SHORT).show();

                // Attempt to add the shortcut here if it failed
                addShortcutToHomeScreen(context, intent);
            }
        } else {
            Log.d(LOG_TAG, "Unexpected broadcast action received.");
        }
    }

    private void addShortcutToHomeScreen(Context context, Intent originalIntent) {
        String shortcutName = originalIntent.getStringExtra("shortcut_name");
        Bitmap shortcutIcon = originalIntent.getParcelableExtra("shortcut_icon");
        Intent shortcutIntent = originalIntent.getParcelableExtra(Intent.EXTRA_SHORTCUT_INTENT);

        if (shortcutName != null && shortcutIcon != null && shortcutIntent != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ShortcutManager shortcutManager = context.getSystemService(ShortcutManager.class);

                if (shortcutManager != null && shortcutManager.isRequestPinShortcutSupported()) {
                    String path = shortcutIntent.getStringExtra("shortcut_path");
                    String destination = path != null && !path.isEmpty()
                            ? shortcutIntent.getIntExtra("container_id", 0) + ":" + path
                            : shortcutIntent.toUri(Intent.URI_INTENT_SCHEME);
                    String pinId = java.util.UUID.nameUUIDFromBytes(
                            destination.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
                    ShortcutInfo pinShortcutInfo = new ShortcutInfo.Builder(context, pinId)
                            .setShortLabel(shortcutName)
                            .setIcon(Icon.createWithBitmap(shortcutIcon))
                            .setIntent(shortcutIntent)
                            .build();

                    Log.d(LOG_TAG, "Requesting pin shortcut from the BroadcastReceiver...");
                    boolean result = shortcutManager.requestPinShortcut(pinShortcutInfo, null);
                    Log.d(LOG_TAG, "Pin shortcut requested with result: " + result);

                    if (result) {
                        Toast.makeText(context, UiStrings.get(R.string.l_sc_shortcut_added_successfully_from_broadcastreceiver), Toast.LENGTH_SHORT).show();
                    } else {
                        Log.e(LOG_TAG, "Failed to add shortcut from BroadcastReceiver.");
                    }
                }
            } else {
                // Fallback for older versions (API < 26)
                Intent addIntent = new Intent();
                addIntent.putExtra(Intent.EXTRA_SHORTCUT_INTENT, shortcutIntent);
                addIntent.putExtra(Intent.EXTRA_SHORTCUT_NAME, shortcutName);
                addIntent.putExtra(Intent.EXTRA_SHORTCUT_ICON, shortcutIcon);
                addIntent.setAction("com.android.launcher.action.INSTALL_SHORTCUT");

                try {
                    context.sendBroadcast(addIntent);
                    Log.d(LOG_TAG, "Sent broadcast to install shortcut from BroadcastReceiver.");
                    Toast.makeText(context, UiStrings.get(R.string.l_sc_shortcut_added_successfully_broadcast), Toast.LENGTH_SHORT).show();
                } catch (Exception e) {
                    Log.e(LOG_TAG, "Error sending broadcast for installing shortcut: " + e.getMessage(), e);
                    Toast.makeText(context, UiStrings.get(R.string.l_sc_failed_to_add_shortcut_via_broadcast), Toast.LENGTH_SHORT).show();
                }
            }
        } else {
            Log.e(LOG_TAG, "Missing shortcut data, cannot add to home screen.");
        }
    }
}



