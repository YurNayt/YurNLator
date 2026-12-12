package com.winlator.cmod.contentdialog;

import android.app.AlertDialog;
import android.content.Context;
import android.widget.Button;

import com.winlator.cmod.R;
import com.winlator.cmod.core.GpuModelCatalog;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

final class GpuModelPicker {
    private GpuModelPicker() {}

    static void bind(Button button, String selected, boolean allowDevice, Consumer<String> onSelected) {
        Context context = button.getContext();
        String deviceLabel = context.getString(R.string.l_lbl_device);
        button.setText(GpuModelCatalog.DEVICE.equals(selected) ? deviceLabel : selected);
        Consumer<String> pick = name -> {
            button.setText(GpuModelCatalog.DEVICE.equals(name) ? deviceLabel : name);
            onSelected.accept(name);
        };
        button.setOnClickListener(view -> {
            Map<String, List<String>> catalog = GpuModelCatalog.load(context);
            List<String> vendors = new ArrayList<>(catalog.keySet());
            List<String> choices = new ArrayList<>(vendors);
            if (allowDevice) choices.add(0, deviceLabel);
            new AlertDialog.Builder(context)
                    .setTitle(R.string.l_lbl_gpu_name)
                    .setItems(choices.toArray(new String[0]), (dialog, position) -> {
                        if (allowDevice && position == 0) {
                            pick.accept(GpuModelCatalog.DEVICE);
                            return;
                        }
                        String vendor = vendors.get(position - (allowDevice ? 1 : 0));
                        List<String> models = catalog.get(vendor);
                        new AlertDialog.Builder(context)
                                .setTitle(vendor)
                                .setItems(models.toArray(new String[0]), (modelsDialog, index) -> pick.accept(models.get(index)))
                                .show();
                    })
                    .show();
        });
    }
}
