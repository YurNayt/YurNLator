package com.winlator.cmod;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.compose.ui.platform.ComposeView;
import androidx.fragment.app.Fragment;
import androidx.preference.PreferenceManager;

import com.winlator.cmod.contentdialog.ContentDialog;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.core.Callback;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.HttpUtils;
import com.winlator.cmod.inputcontrols.ControlsProfile;
import com.winlator.cmod.inputcontrols.LayoutSet;
import com.winlator.cmod.inputcontrols.LayoutSets;
import com.winlator.cmod.inputcontrols.LayoutSlot;
import com.winlator.cmod.inputcontrols.ExternalController;
import com.winlator.cmod.inputcontrols.InputControlsManager;
import com.winlator.cmod.ui.inputcontrols.InputControllerItem;
import com.winlator.cmod.ui.inputcontrols.InputControlsCallbacks;
import com.winlator.cmod.ui.inputcontrols.InputControlsComposeHost;
import com.winlator.cmod.ui.inputcontrols.InputControlsModel;
import com.winlator.cmod.ui.inputcontrols.InputProfileItem;
import com.winlator.cmod.widget.InputControlsView;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;

public class InputControlsFragment extends Fragment {
    private static final String INPUT_CONTROLS_URL =
            "https://raw.githubusercontent.com/brunodev85/winlator/main/input_controls/%s";
    private static final String ARG_SELECTED_PROFILE_ID = "selected_profile_id";

    private InputControlsManager manager;
    private ControlsProfile currentProfile;
    private Callback<ControlsProfile> importProfileCallback;
    private SharedPreferences preferences;
    private ComposeView composeView;
    private ArrayList<ExternalController> visibleControllers = new ArrayList<>();
    private int selectedProfileId;

    public InputControlsFragment() {
    }

    public static InputControlsFragment newInstance(int selectedProfileId) {
        InputControlsFragment fragment = new InputControlsFragment();
        Bundle args = new Bundle();
        args.putInt(ARG_SELECTED_PROFILE_ID, selectedProfileId);
        fragment.setArguments(args);
        return fragment;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(false);
        manager = new InputControlsManager(requireContext());
        selectedProfileId = getArguments() != null
                ? getArguments().getInt(ARG_SELECTED_PROFILE_ID, 0)
                : 0;
        preferences = PreferenceManager.getDefaultSharedPreferences(requireContext());
    }

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState
    ) {
        Context context = requireContext();
        currentProfile = selectedProfileId > 0 ? manager.getProfile(selectedProfileId) : null;
        composeView = InputControlsComposeHost.create(context, buildModel(), createCallbacks());
        return composeView;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        ((AppCompatActivity) requireActivity()).getSupportActionBar().setTitle(R.string.input_controls);
    }

    /** Controllers that connect or leave while this screen is open show up at once. */
    private final android.hardware.input.InputManager.InputDeviceListener deviceListener =
            new android.hardware.input.InputManager.InputDeviceListener() {
        @Override public void onInputDeviceAdded(int deviceId) { refreshSoon(); }
        @Override public void onInputDeviceRemoved(int deviceId) { refreshSoon(); }
        @Override public void onInputDeviceChanged(int deviceId) { refreshSoon(); }
    };
    private final android.os.Handler refreshHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable refreshRunnable = this::refreshCompose;

    /** A pad's devices (pad, touchpad, motion sensors) arrive one by one and get their sources a
     *  moment later: refresh now and once more after they settle. */
    private void refreshSoon() {
        refreshHandler.removeCallbacks(refreshRunnable);
        refreshHandler.post(refreshRunnable);
        refreshHandler.postDelayed(refreshRunnable, 800);
    }

    @Override
    public void onStart() {
        super.onStart();
        refreshCompose();
        android.hardware.input.InputManager im = (android.hardware.input.InputManager) requireContext().getSystemService(Context.INPUT_SERVICE);
        if (im != null) im.registerInputDeviceListener(deviceListener, refreshHandler);
    }

    @Override
    public void onStop() {
        android.hardware.input.InputManager im = (android.hardware.input.InputManager) requireContext().getSystemService(Context.INPUT_SERVICE);
        if (im != null) im.unregisterInputDeviceListener(deviceListener);
        refreshHandler.removeCallbacksAndMessages(null);
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        composeView = null;
        super.onDestroyView();
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != MainActivity.OPEN_FILE_REQUEST_CODE
                || resultCode != Activity.RESULT_OK
                || data == null
                || data.getData() == null) return;

        try {
            ControlsProfile importedProfile = manager.importProfile(
                    new JSONObject(FileUtils.readString(requireContext(), data.getData()))
            );
            if (importProfileCallback != null) importProfileCallback.call(importedProfile);
        }
        catch (Exception e) {
            AppUtils.showToast(requireContext(), R.string.unable_to_import_profile);
        }
        finally {
            importProfileCallback = null;
        }
    }

    private InputControlsCallbacks createCallbacks() {
        return new InputControlsCallbacks() {
            @Override
            public void onProfileSelected(int profileId) {
                selectedProfileId = profileId;
                currentProfile = profileId > 0 ? manager.getProfile(profileId) : null;
                refreshCompose();
            }

            @Override
            public void onOpacityChanged(int percent) {
                int snapped = Math.max(0, Math.min(100, Math.round(percent / 5.0f) * 5));
                preferences.edit().putFloat("overlay_opacity", snapped / 100.0f).apply();
                refreshCompose();
            }

            @Override
            public void onProfilesChanged(int selected) {
                if (selected == -1) {
                    ContentDialog.prompt(requireContext(), R.string.profile_name, null, name -> {
                        ControlsProfile created = manager.createProfile(name);
                        if (selectedProfileId < -1) {
                            LayoutSet set = LayoutSets.find(requireContext(), selectedProfileId, manager);
                            if (set != null && set.getSlots().size() < LayoutSet.LIMIT) {
                                ArrayList<LayoutSlot> slots = new ArrayList<>(set.getSlots());
                                String requestedLabel = created.getName().trim();
                                if (requestedLabel.isEmpty()) requestedLabel = getString(R.string.layout_member_name, slots.size() + 1);
                                String label = uniqueLayoutLabel(slots, requestedLabel);
                                slots.add(new LayoutSlot(created.id, label));
                                LayoutSets.save(requireContext(), new LayoutSet(set.getId(), set.getName(), slots));
                                currentProfile = null;
                            } else {
                                currentProfile = created;
                                selectedProfileId = created.id;
                            }
                        } else {
                            currentProfile = created;
                            selectedProfileId = created.id;
                        }
                        refreshCompose();
                        launchEditor(created.id);
                    });
                    return;
                }
                manager.loadProfiles(false);
                onProfileSelected(selected);
            }

            @Override
            public void onEditProfile() {
                LayoutSet set = selectedLayoutSet();
                if (set != null) {
                    ContentDialog.prompt(requireContext(), R.string.layout_set_name, set.getName(), name -> {
                        String title = name.trim();
                        if (title.isEmpty() || title.equals(set.getName())) return;
                        if (title.toLowerCase(java.util.Locale.ROOT).contains("template")) {
                            AppUtils.showToast(requireContext(), R.string.layout_template_name);
                            return;
                        }
                        if (layoutNameTaken(title, set.getId())) {
                            AppUtils.showToast(requireContext(), R.string.l_ed_container_name_taken);
                            return;
                        }
                        LayoutSet renamed = set.copy(set.getId(), title, set.getSlots());
                        if (!renamed.valid()) {
                            AppUtils.showToast(requireContext(), R.string.layout_new_failed);
                            return;
                        }
                        LayoutSets.save(requireContext(), renamed);
                        refreshCompose();
                    });
                    return;
                }
                if (currentProfile == null) {
                    showNoProfileToast();
                    return;
                }
                ContentDialog.prompt(
                        requireContext(),
                        R.string.profile_name,
                        currentProfile.getName(),
                        name -> {
                            currentProfile.setName(name);
                            currentProfile.save();
                            refreshCompose();
                        }
                );
            }

            @Override
            public void onDuplicateProfile() {
                LayoutSet set = selectedLayoutSet();
                if (set != null) {
                    ContentDialog.confirm(requireContext(), R.string.do_you_want_to_duplicate_this_profile,
                            () -> duplicateSet(set));
                    return;
                }
                if (currentProfile == null) {
                    showNoProfileToast();
                    return;
                }
                ContentDialog.confirm(
                        requireContext(),
                        R.string.do_you_want_to_duplicate_this_profile,
                        () -> {
                            currentProfile = manager.duplicateProfile(currentProfile);
                            refreshCompose();
                        }
                );
            }

            @Override
            public void onRemoveProfile() {
                LayoutSet set = selectedLayoutSet();
                if (set != null) {
                    ContentDialog.confirm(requireContext(), R.string.layout_set_delete, () -> {
                        LayoutSets.INSTANCE.remove(requireContext(), set.getId());
                        onProfileSelected(0);
                    });
                    return;
                }
                if (currentProfile == null) {
                    showNoProfileToast();
                    return;
                }
                ContentDialog.confirm(
                        requireContext(),
                        R.string.do_you_want_to_remove_this_profile,
                        () -> {
                            manager.removeProfile(currentProfile);
                            currentProfile = null;
                            refreshCompose();
                        }
                );
            }

            @Override
            public void onImportProfile() {
                showImportOptions();
            }

            @Override
            public void onExportProfile() {
                LayoutSet set = selectedLayoutSet();
                if (set == null) {
                    exportProfile(currentProfile);
                    return;
                }
                String[] labels = new String[set.getSlots().size()];
                for (int i = 0; i < labels.length; i++) labels[i] = set.getSlots().get(i).getLabel();
                new AlertDialog.Builder(requireContext())
                        .setTitle(R.string.layout_switch_title)
                        .setItems(labels, (dialog, index) ->
                                exportProfile(manager.getProfile(set.getSlots().get(index).getId())))
                        .show();
            }

            @Override
            public void onOpenEditor() {
                openControlsEditor();
            }

            @Override
            public void onOpenLayout(int profileId) {
                ControlsProfile member = manager.getProfile(profileId);
                if (member != null) launchEditor(member.id);
                else showNoProfileToast();
            }

            @Override
            public void onDuplicateLayout(int profileId) {
                LayoutSet set = LayoutSets.find(requireContext(), selectedProfileId, manager);
                ControlsProfile source = manager.getProfile(profileId);
                if (set == null || source == null || set.getSlots().size() >= LayoutSet.LIMIT) return;
                ContentDialog.confirm(requireContext(), R.string.do_you_want_to_duplicate_this_profile, () -> {
                    ControlsProfile duplicate = manager.duplicateProfile(source);
                    if (duplicate == null) {
                        AppUtils.showToast(requireContext(), R.string.layout_new_failed);
                        return;
                    }
                    ArrayList<LayoutSlot> slots = new ArrayList<>(set.getSlots());
                    String label = uniqueLayoutLabel(slots, duplicate.getName());
                    slots.add(new LayoutSlot(duplicate.id, label));
                    LayoutSets.save(requireContext(), new LayoutSet(set.getId(), set.getName(), slots));
                    currentProfile = null;
                    selectedProfileId = set.getId();
                    refreshCompose();
                });
            }

            @Override
            public void onRemoveLayout(int profileId) {
                ControlsProfile member = manager.getProfile(profileId);
                if (member == null) return;
                ContentDialog.confirm(requireContext(), R.string.do_you_want_to_remove_this_profile, () -> {
                    manager.removeProfile(member);
                    currentProfile = null;
                    refreshCompose();
                });
            }

            @Override
            public void onOpenController(int index) {
                openController(index);
            }

            @Override
            public void onRemoveController(int index) {
                removeController(index);
            }
        };
    }

    private LayoutSet selectedLayoutSet() {
        return LayoutSets.find(requireContext(), selectedProfileId, manager);
    }

    private boolean layoutNameTaken(String name, int exceptId) {
        for (LayoutSet set : LayoutSets.all(requireContext())) {
            if (set.getId() != exceptId && set.getName().equalsIgnoreCase(name)) return true;
        }
        for (ControlsProfile profile : manager.getProfiles()) {
            if (profile.getName().equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    private void duplicateSet(LayoutSet set) {
        ArrayList<ControlsProfile> copies = new ArrayList<>();
        ArrayList<LayoutSlot> slots = new ArrayList<>();
        try {
            for (LayoutSlot slot : set.getSlots()) {
                ControlsProfile source = manager.getProfile(slot.getId());
                ControlsProfile copy = source == null ? null : manager.duplicateProfile(source);
                if (copy == null) throw new IllegalStateException("Profile copy failed");
                copies.add(copy);
                slots.add(new LayoutSlot(copy.id, slot.getLabel()));
            }
            int suffix = 1;
            String name;
            do {
                name = set.getName() + " (" + suffix++ + ")";
            } while (layoutNameTaken(name, 0));
            int id = LayoutSets.INSTANCE.newId(requireContext());
            LayoutSets.save(requireContext(), new LayoutSet(id, name, slots));
            selectedProfileId = id;
        } catch (RuntimeException error) {
            for (ControlsProfile copy : copies) manager.removeProfile(copy);
            AppUtils.showToast(requireContext(), R.string.layout_new_failed);
        }
        refreshCompose();
    }

    private static String uniqueLayoutLabel(ArrayList<LayoutSlot> slots, String requested) {
        String label = requested;
        int suffix = 2;
        while (hasLayoutLabel(slots, label)) label = requested + " (" + suffix++ + ")";
        return label;
    }

    private static boolean hasLayoutLabel(ArrayList<LayoutSlot> slots, String label) {
        for (LayoutSlot slot : slots) if (slot.getLabel().equalsIgnoreCase(label)) return true;
        return false;
    }

    private InputControlsModel buildModel() {
        ArrayList<InputProfileItem> profileItems = new ArrayList<>();
        LayoutSet selectedSet = null;
        if (currentProfile != null) selectedProfileId = currentProfile.id;
        for (LayoutSet set : LayoutSets.all(requireContext())) {
            boolean available = false;
            for (LayoutSlot slot : set.getSlots()) {
                if (manager.getProfile(slot.getId()) != null) { available = true; break; }
            }
            if (!available) continue;
            profileItems.add(new InputProfileItem(set.getId(), "▤  " + set.getName()));
            if (selectedProfileId == set.getId()) selectedSet = LayoutSets.find(requireContext(), selectedProfileId, manager);
        }
        for (ControlsProfile profile : manager.getProfiles()) {
            profileItems.add(new InputProfileItem(profile.id, profile.getName()));
        }

        visibleControllers = collectVisibleControllers();
        ArrayList<InputControllerItem> controllerItems = new ArrayList<>();
        for (int index = 0; index < visibleControllers.size(); index++) {
            ExternalController controller = visibleControllers.get(index);
            controllerItems.add(new InputControllerItem(
                    index,
                    controller.getName(),
                    controller.getControllerBindingCount(),
                    controller.isConnected()
            ));
        }

        int opacity = Math.round(preferences.getFloat(
                "overlay_opacity",
                InputControlsView.DEFAULT_OVERLAY_OPACITY
        ) * 100.0f);
        return new InputControlsModel(
                profileItems,
                selectedSet != null ? selectedSet.getId() : currentProfile != null ? currentProfile.id : 0,
                selectedSet,
                opacity,
                controllerItems
        );
    }

    private ArrayList<ExternalController> collectVisibleControllers() {
        ArrayList<ExternalController> controllers = currentProfile != null
                ? currentProfile.loadControllers()
                : new ArrayList<>();
        for (ExternalController connected : ExternalController.getControllers()) {
            if (!controllers.contains(connected)) controllers.add(connected);
        }
        return controllers;
    }

    private void refreshCompose() {
        if (composeView != null && manager != null && preferences != null) {
            InputControlsComposeHost.update(composeView, buildModel());
        }
    }

    private void showNoProfileToast() {
        AppUtils.showToast(requireContext(), R.string.no_profile_selected);
    }

    private void showImportOptions() {
        String[] options = {"Open local profile", "Download profiles"};
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.import_profile)
                .setItems(options, (dialog, which) -> {
                    if (which == 0) openProfileFile();
                    else downloadProfileList();
                })
                .show();
    }

    private void openProfileFile() {
        importProfileCallback = importedProfile -> {
            currentProfile = importedProfile;
            refreshCompose();
        };
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        requireActivity().startActivityFromFragment(
                this,
                intent,
                MainActivity.OPEN_FILE_REQUEST_CODE
        );
    }

    private void exportProfile(ControlsProfile profile) {
        if (profile == null) {
            showNoProfileToast();
            return;
        }
        File exportedFile = manager.exportProfile(profile);
        if (exportedFile != null) {
            AppUtils.showToast(
                    requireContext(),
                    getString(R.string.profile_exported_to) + " " + exportedFile.getPath()
            );
        }
    }

    private void openControlsEditor() {
        if (currentProfile == null) {
            showNoProfileToast();
            return;
        }
        launchEditor(currentProfile.id);
    }

    private void launchEditor(int profileId) {
        Intent intent = new Intent(requireContext(), ControlsEditorActivity.class);
        intent.putExtra("profile_id", profileId);
        startActivity(intent);
        requireActivity().overridePendingTransition(R.anim.slide_in_up, R.anim.slide_out_down);
    }

    private void openController(int index) {
        if (currentProfile == null) {
            showNoProfileToast();
            return;
        }
        if (index < 0 || index >= visibleControllers.size()) return;
        ExternalController controller = visibleControllers.get(index);
        Intent intent = new Intent(requireContext(), ExternalControllerBindingsActivity.class);
        intent.putExtra("profile_id", currentProfile.id);
        intent.putExtra("controller_id", controller.getId());
        startActivity(intent);
        requireActivity().overridePendingTransition(R.anim.slide_in_up, R.anim.slide_out_down);
    }

    private void removeController(int index) {
        if (currentProfile == null || index < 0 || index >= visibleControllers.size()) return;
        ExternalController controller = visibleControllers.get(index);
        ContentDialog.confirm(
                requireContext(),
                R.string.do_you_want_to_remove_this_controller,
                () -> {
                    currentProfile.removeController(controller);
                    currentProfile.save();
                    refreshCompose();
                }
        );
    }

    private void downloadSelectedProfiles(String[] items, ArrayList<Integer> positions) {
        MainActivity activity = (MainActivity) requireActivity();
        activity.preloaderDialog.show(R.string.downloading_file);
        currentProfile = null;
        AtomicInteger processedItemCount = new AtomicInteger();

        for (int position : positions) {
            HttpUtils.download(String.format(INPUT_CONTROLS_URL, items[position]), content -> {
                try {
                    if (content != null) manager.importProfile(new JSONObject(content));
                }
                catch (JSONException ignored) {
                }
                if (processedItemCount.incrementAndGet() == positions.size()) {
                    activity.runOnUiThread(() -> {
                        activity.preloaderDialog.close();
                        refreshCompose();
                    });
                }
            });
        }
    }

    private void downloadProfileList() {
        MainActivity activity = (MainActivity) requireActivity();
        activity.preloaderDialog.show(R.string.loading);
        HttpUtils.download(String.format(INPUT_CONTROLS_URL, "index.txt"), content ->
                activity.runOnUiThread(() -> {
                    activity.preloaderDialog.close();
                    if (content == null) {
                        AppUtils.showToast(activity, R.string.unable_to_load_profile_list);
                        return;
                    }
                    String[] items = content.split("\\n");
                    ContentDialog.showMultipleChoiceList(
                            activity,
                            R.string.import_profile,
                            items,
                            positions -> {
                                if (!positions.isEmpty()) {
                                    ContentDialog.confirm(
                                            activity,
                                            R.string.do_you_want_to_download_the_selected_profiles,
                                            () -> downloadSelectedProfiles(items, positions)
                                    );
                                }
                            }
                    );
                })
        );
    }
}
