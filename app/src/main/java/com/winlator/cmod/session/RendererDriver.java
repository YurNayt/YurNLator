package com.winlator.cmod.session;

import android.app.Activity;
import android.util.Log;
import android.widget.Toast;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.contents.AdrenotoolsManager;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.core.GPUInformation;
import com.winlator.cmod.core.RendererDriverGuard;
import com.winlator.cmod.widget.VulkanXServerView;

/**
 * The Vulkan driver the X11 screen renderer loads into the app's own process: the renderer driver
 * set for the game / container, else the game's graphics driver. The system driver instead on
 * non-Adreno GPUs (a custom driver such as PanVK took the whole app down there) and for a driver
 * that crashed the app in the renderer before ({@link RendererDriverGuard}); the game keeps its
 * own driver either way. Moved out of the game screen (base migration).
 */
public final class RendererDriver {
    private static final String TAG = "RendererDriver";

    private RendererDriver() {}

    public static void apply(Activity activity, VulkanXServerView renderer, Container container, Shortcut shortcut,
                             String graphicsDriverVersion) {
        String[] driver = resolve(activity, container, shortcut, graphicsDriverVersion);
        if (!driver[1].isEmpty()) {
            renderer.resolvedRendererDriver = new java.io.File(driver[0]).getName();
            renderer.setDriverInfo(driver[0], driver[1], AppUtils.getNativeLibDir(activity));
        }
    }

    public static boolean follows(Container container, Shortcut shortcut, String vulkan) {
        if (container == null) return true;
        String key = "rendererDriverFollowsVulkan";
        if (shortcut != null) {
            String flag = shortcut.getExtra(key);
            String own = shortcut.getExtra("rendererDriverId");
            if (!flag.isEmpty() || (!own.isEmpty() && !own.equalsIgnoreCase(container.getRendererDriverId())))
                return RendererPolicy.follows(flag, shortcut.getRendererDriverId(), vulkan);
        }
        // An inherited legacy renderer was paired with the container's driver, even if the
        // shortcut now overrides only the guest driver.
        String version = shortcut == null ? vulkan : com.winlator.cmod.contentdialog.GraphicsDriverConfigDialog
                .getVersion(container.getGraphicsDriverConfig());
        return RendererPolicy.follows(container.getExtra(key), container.getRendererDriverId(), version);
    }

    static String[] resolve(Activity activity, Container container, Shortcut shortcut, String graphicsDriverVersion) {
        String id = shortcut != null ? shortcut.getRendererDriverId()
                : (container != null ? container.getRendererDriverId() : "");
        id = RendererPolicy.select(follows(container, shortcut, graphicsDriverVersion), id, graphicsDriverVersion);
        if (id == null || id.isEmpty()) id = graphicsDriverVersion;
        if (custom(id) && !GPUInformation.isAdrenoGPU(activity)) {
            Log.d(TAG, "Renderer driver " + id + " ignored on non-Adreno GPU: system driver");
            id = null;
        }
        if (custom(id) && RendererDriverGuard.blocked(activity, id)) {
            Log.w(TAG, "Renderer driver " + id + " crashed the app before: system driver");
            Toast.makeText(activity, com.winlator.cmod.ui.UiStrings.get(com.winlator.cmod.R.string.l_rd_blocked, id), Toast.LENGTH_LONG).show();
            id = null;
        }
        if (!custom(id)) return new String[]{"", ""};
        RendererDriverGuard.arm(activity, id);
        try {
            String path = activity.getFilesDir().getAbsolutePath() + "/contents/adrenotools/" + id + "/";
            String library = new AdrenotoolsManager(activity).getLibraryName(id);
            if (!library.isEmpty()) return new String[]{path, library};
        } catch (Exception e) {
            Log.w(TAG, "renderer driver " + id, e);
        }
        return new String[]{"", ""};
    }

    private static boolean custom(String id) {
        return id != null && !id.isEmpty() && !id.equalsIgnoreCase("system");
    }
}
