package com.winlator.cmod.contentdialog;

import android.content.Context;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.Spinner;

import com.winlator.cmod.R;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.core.EnvVars;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.KeyValueSet;
import com.winlator.cmod.core.StringUtils;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public class WineD3DConfigDialog extends ContentDialog {
    public static String DEFAULT_CONFIG = Container.DEFAULT_DXWRAPPERCONFIG;
    public static String[] csmtValues = { "Enabled", "Disabled" };
    public static String[] strictShaderMathValues = { "Enabled", "Disabled" };
    public static String[] offscreenRenderingModeValues = { "fbo", "backbuffer" };
    public static String[] rendererValues = { "gl", "vulkan", "gdi" };

    public WineD3DConfigDialog(View anchor) {
        super(anchor.getContext(), R.layout.wined3d_config_dialog);
        Context context = anchor.getContext();
        findViewById(R.id.FrameLayout).getLayoutParams().width = AppUtils.getPreferredDialogWidth(context);
        setIcon(R.drawable.icon_settings);
        setTitle("WineD3D " + context.getString(R.string.configuration));

        final Spinner sCSMT = findViewById(R.id.SCSMT);
        final Button gpuPicker = findViewById(R.id.SGPUName);
        final Spinner sVideoMemorySize = findViewById(R.id.SVideoMemorySize);
        final Spinner sStrictShaderMath = findViewById(R.id.SStrictShaderMath);
        final Spinner sOffscreenRenderingMode = findViewById(R.id.SOffscreenRenderingMode);
        final Spinner sRenderer = findViewById(R.id.SRenderer);

        ArrayAdapter<String> csmtAdapter = new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, csmtValues);
        sCSMT.setAdapter(csmtAdapter);

        ArrayAdapter<String> ssmAdapter = new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, strictShaderMathValues);
        sStrictShaderMath.setAdapter(ssmAdapter);

        ArrayAdapter<String> ormAdapter = new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, offscreenRenderingModeValues);
        sOffscreenRenderingMode.setAdapter(ormAdapter);

        ArrayAdapter<String> rendererAdapter = new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, rendererValues);
        sRenderer.setAdapter(rendererAdapter);

        KeyValueSet config = parseConfig(anchor.getTag());

        sCSMT.setSelection(config.get("csmt").equals("3") ? 0 : 1);
        sStrictShaderMath.setSelection(config.get("strict_shader_math").equals("1") ? 0 : 1);
        AppUtils.setSpinnerSelectionFromValue(sOffscreenRenderingMode, config.get("OffscreenRenderingMode"));
        String gpuName = config.get("gpuName");
        if (gpuName == null || gpuName.trim().isEmpty()) {
            gpuName = parseConfig(null).get("gpuName");
        }
        config.put("gpuName", gpuName);
        GpuModelPicker.bind(gpuPicker, gpuName, false, name -> config.put("gpuName", name));
        AppUtils.setSpinnerSelectionFromValue(sRenderer, config.get("renderer"));
        AppUtils.setSpinnerSelectionFromNumber(sVideoMemorySize, config.get("videoMemorySize"));

        setOnConfirmCallback(() -> {
            config.put("csmt", sCSMT.getSelectedItem().toString().equals("Enabled") ? "3": "0");
            config.put("strict_shader_math", sStrictShaderMath.getSelectedItem().toString().equals("Enabled") ? "1" : "0");
            config.put("OffscreenRenderingMode", sOffscreenRenderingMode.getSelectedItem().toString());
            config.put("videoMemorySize", StringUtils.parseNumber(sVideoMemorySize.getSelectedItem().toString()));
            config.put("renderer", sRenderer.getSelectedItem().toString());
            anchor.setTag(config.toString());
        });

    }

    public static KeyValueSet parseConfig(Object config) {
        String data = config != null && !config.toString().isEmpty() ? config.toString() :  DEFAULT_CONFIG;
        return new KeyValueSet(data);
    }

    public static String getDeviceIdFromGPUName(Context context, String gpuName) {
        String gpuNameList = FileUtils.readString(context, "gpu_cards.json");
        String deviceId = "";
        try {
            JSONArray jsonArray = new JSONArray(gpuNameList);
            for (int i = 0; i < jsonArray.length(); i++) {
                JSONObject jobj = jsonArray.getJSONObject(i);
                if (jobj.getString("name").contains(gpuName)) {
                    deviceId = jobj.getString("deviceID");
                }
            }
        }
        catch (JSONException e) {
        }

        return deviceId;
    }

    public static String getVendorIdFromGPUName(Context context, String gpuName) {
        String gpuNameList = FileUtils.readString(context, "gpu_cards.json");
        String vendorId = "";
        try {
            JSONArray jsonArray = new JSONArray(gpuNameList);
            for (int i = 0; i < jsonArray.length(); i++) {
                JSONObject jobj = jsonArray.getJSONObject(i);
                if (jobj.getString("name").contains(gpuName)) {
                    vendorId = jobj.getString("vendorID");
                }
            }
        }
        catch (JSONException e) {
        }

        return vendorId;
    }

    public static void setEnvVars(Context context, KeyValueSet config, EnvVars vars) {
        String deviceID = getDeviceIdFromGPUName(context, config.get("gpuName"));
        String vendorID = getVendorIdFromGPUName(context, config.get("vendorID"));
        String wined3dConfig = "csmt=0x" + config.get("csmt") + ",strict_shader_math=0x" + config.get("strict_shader_math") + ",OffscreenRenderingMode=" + config.get("OffscreenRenderingMode") + ",VideoMemorySize=" + config.get("videoMemorySize") + ",VideoPciDeviceID=" + deviceID + ",VideoPciVendorID=" + vendorID + ",renderer=" + config.get("renderer");
        vars.put("WINE_D3D_CONFIG", wined3dConfig);
    }
}
