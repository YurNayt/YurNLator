package com.winlator.cmod;

import com.winlator.cmod.ui.UiStrings;
import com.winlator.cmod.ui.inputcontrols.ControlsEditorToolbar;
import com.winlator.cmod.ui.inputcontrols.ControlIcons;
import com.winlator.cmod.ui.inputcontrols.EditorChoices;
import androidx.recyclerview.widget.RecyclerView;
import com.winlator.cmod.ui.theme.WinlatorLegacyTheme;
import androidx.compose.ui.platform.ComposeView;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.ScaleDrawable;
import android.view.Gravity;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.content.SharedPreferences;
import android.provider.MediaStore;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.os.Environment;
import android.util.Log;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import com.winlator.cmod.R;
import com.winlator.cmod.contentdialog.ContentDialog;

import com.winlator.cmod.inputcontrols.Binding;
import com.winlator.cmod.inputcontrols.ControlElement;
import com.winlator.cmod.inputcontrols.ControlsProfile;
import com.winlator.cmod.inputcontrols.InputControlsManager;
import com.winlator.cmod.math.Mathf;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.core.UnitUtils;
import com.winlator.cmod.widget.InputControlsView;
import com.winlator.cmod.widget.NumberPicker;

public class ControlsEditorActivity extends AppCompatActivity {
    private InputControlsView inputControlsView;
    private ControlsProfile profile;
    private ControlElement pendingIconElement = null;
    private int pendingBuiltinOverrideId = -1;
    private static final int PICK_ICON_REQUEST = 7001;
    private static final int PICK_ICON_ZIP = 7002;
    private PopupWindow settingsPanel;
    private View lastSettingsAnchor;

    private static File getCustomIconsDir() {
        return new File(Environment.getExternalStorageDirectory(), "winlator/custom_icons");
    }

    static File getBuiltinOverridePath(int iconId) {
        return new File(getCustomIconsDir(), "override_" + iconId + ".png");
    }

    @Override
    public void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        AppUtils.hideSystemUI(this);
        setContentView(R.layout.controls_editor_activity);

        inputControlsView = new InputControlsView(this);
        inputControlsView.setEditMode(true);
        inputControlsView.setOverlayOpacity(1.0f);

        profile = InputControlsManager.loadProfile(this, ControlsProfile.getProfileFile(this, getIntent().getIntExtra("profile_id", 0)));
        if (profile == null) {
            android.util.Log.e("ControlsEditor", "Profile not found for id=" + getIntent().getIntExtra("profile_id", 0));
            AppUtils.showToast(this, R.string.no_profile_selected);
            finish();
            return;
        }
        inputControlsView.setProfile(profile);

        FrameLayout container = findViewById(R.id.FLContainer);
        container.addView(inputControlsView, 0);

        ComposeView toolbar = findViewById(R.id.editor_toolbar);
        ControlsEditorToolbar.bind(toolbar, profile.getName(), () -> {
            if (!inputControlsView.addElement()) AppUtils.showToast(this, R.string.no_profile_selected);
        }, () -> {
            if (inputControlsView.getSelectedElement() != null) showControlElementSettings(toolbar);
            else AppUtils.showToast(this, R.string.no_control_element_selected);
        }, () -> showSchemeColorPicker(toolbar), () -> {
            if (!inputControlsView.removeElement()) AppUtils.showToast(this, R.string.no_control_element_selected);
        }, this::finish);
    }

    @Override
    protected void onResume() {
        super.onResume();
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
            if (!prefs.getBoolean("mix_warning_shown_v4", false)) {
                ContentDialog.alert(this, R.string.warning_gamepad_mouse_mix, () -> {
                    prefs.edit().putBoolean("mix_warning_shown_v4", true).apply();
                });
            }
        }, 500);
    }

    private static GradientDrawable roundedFill(int color, int radiusDp) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(UnitUtils.dpToPx(radiusDp));
        return shape;
    }

    private void styleSlider(SeekBar slider, TextView value) {
        int accent = WinlatorLegacyTheme.primary(this);
        int rail = 0xff404c5e;
        int trackHeight = Math.round(UnitUtils.dpToPx(8));
        // Scale the filled segment so its moving end stays rounded at every value.
        LayerDrawable track = new LayerDrawable(new Drawable[] {
                roundedFill(rail, 4),
                new ScaleDrawable(roundedFill(accent, 4), Gravity.LEFT, 1f, -1f)
        });
        track.setId(0, android.R.id.background);
        track.setId(1, android.R.id.progress);
        for (int i = 0; i < track.getNumberOfLayers(); i++) {
            track.setLayerHeight(i, trackHeight);
            track.setLayerGravity(i, Gravity.CENTER_VERTICAL | Gravity.FILL_HORIZONTAL);
        }
        slider.setProgressDrawable(track);
        slider.setProgressBackgroundTintList(ColorStateList.valueOf(rail));
        slider.setProgressTintList(ColorStateList.valueOf(accent));
        GradientDrawable thumb = roundedFill(accent, 5);
        thumb.setSize(trackHeight, Math.round(UnitUtils.dpToPx(28)));
        slider.setThumb(thumb);
        slider.setThumbTintList(ColorStateList.valueOf(accent));
        slider.setSplitTrack(false);
        int inset = Math.round(UnitUtils.dpToPx(6));
        slider.setPadding(inset, 0, inset, 0);
        slider.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.round(UnitUtils.dpToPx(48))));
        value.setTextColor(accent);
        value.setBackground(roundedFill(0xff262f3e, (int) WinlatorLegacyTheme.cornerRadius(this)));
        int horizontal = Math.round(UnitUtils.dpToPx(10));
        int vertical = Math.round(UnitUtils.dpToPx(3));
        value.setPadding(horizontal, vertical, horizontal, vertical);
    }

    private PopupWindow showEditorPanel(View anchor, View content, int widthDp) {
        // Legacy spinner and checkbox labels are white in every application theme.
        GradientDrawable panel = new GradientDrawable();
        panel.setColor(0xff1a202a);
        panel.setStroke((int) UnitUtils.dpToPx(1), 0xff384454);
        panel.setCornerRadius(WinlatorLegacyTheme.cornerRadiusPx(this));
        int width = Math.min((int) UnitUtils.dpToPx(widthDp),
                anchor.getRootView().getWidth() - (int) UnitUtils.dpToPx(16));
        // Keep the last scrollable row clear of the system home gesture, even in immersive mode.
        int gap = (int) UnitUtils.dpToPx(6);
        int bottomSpace = (int) UnitUtils.dpToPx(32);
        WindowInsets insets = anchor.getRootWindowInsets();
        if (insets != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            bottomSpace = Math.max(bottomSpace, insets.getMandatorySystemGestureInsets().bottom
                    + (int) UnitUtils.dpToPx(12));
        }
        int[] location = new int[2];
        anchor.getLocationInWindow(location);
        int height = anchor.getRootView().getHeight() - location[1] - anchor.getHeight() - gap - bottomSpace;
        PopupWindow popup = new PopupWindow(content, width, Math.max(1, height), true);
        popup.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        popup.setBackgroundDrawable(panel);
        popup.setElevation(UnitUtils.dpToPx(8));
        popup.setOutsideTouchable(true);
        popup.showAsDropDown(anchor, (anchor.getWidth() - width) / 2, gap);
        return popup;
    }

    private void showSchemeColorPicker(View anchorView) {
        LinearLayout popupContent = new LinearLayout(this);
        popupContent.setOrientation(LinearLayout.VERTICAL);
        int pad = (int)UnitUtils.dpToPx(12);
        popupContent.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText(UiStrings.get(R.string.l_ce_scheme_color));
        title.setTextColor(0xfff2f5fa);
        title.setTextSize(17);
        popupContent.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText(UiStrings.get(R.string.l_ce_applies_to_every_control_that_doesn));
        subtitle.setTextColor(0xffb7c2d1);
        subtitle.setTextSize(13);
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        subtitleParams.topMargin = (int)UnitUtils.dpToPx(2);
        subtitleParams.bottomMargin = (int)UnitUtils.dpToPx(8);
        subtitle.setLayoutParams(subtitleParams);
        popupContent.addView(subtitle);

        TextView opacity = new TextView(this);
        SeekBar slider = new SeekBar(this);
        styleSlider(slider, opacity);
        slider.setMax(100);
        slider.setMin(10);
        slider.setProgress(Math.round(profile.getLayoutOpacity() * 100));
        String label = UiStrings.get(R.string.layout_alpha) + " · ";
        opacity.setText(label + slider.getProgress() + "%");
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) {
                opacity.setText(label + value + "%");
                profile.setLayoutOpacity(value / 100f);
                inputControlsView.invalidate();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) { profile.save(); }
        });
        popupContent.addView(opacity);
        popupContent.addView(slider);

        ScrollView scrollView = new ScrollView(this);
        scrollView.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        final LinearLayout llSchemeColorList = new LinearLayout(this);
        llSchemeColorList.setOrientation(LinearLayout.VERTICAL);
        llSchemeColorList.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        scrollView.addView(llSchemeColorList);
        popupContent.addView(scrollView);

        loadColorSwatches(llSchemeColorList, profile.getThemeColor(), color -> {
            profile.setThemeColor(color);
            profile.save();
            inputControlsView.invalidate();
        });

        showEditorPanel(anchorView, popupContent, 320);
    }

    private void showControlElementSettings(View anchorView) {
        lastSettingsAnchor = anchorView;

        final ControlElement element = inputControlsView.getSelectedElement();
        if (element == null) return;
        View view = LayoutInflater.from(this).inflate(R.layout.control_element_settings, null);

        final Runnable updateLayout = () -> {
            ControlElement.Type type = element.getType();
            view.findViewById(R.id.LLShape).setVisibility(View.GONE);
            view.findViewById(R.id.CBToggleSwitch).setVisibility(View.GONE);
            view.findViewById(R.id.CBTurbo).setVisibility(View.GONE);
            view.findViewById(R.id.LLCustomTextIcon).setVisibility(View.GONE);
            view.findViewById(R.id.LLRangeOptions).setVisibility(View.GONE);

            view.findViewById(R.id.CBMouseMoveMode).setVisibility(type == ControlElement.Type.LAYOUT ? View.GONE : View.VISIBLE);
            if (type == ControlElement.Type.LAYOUT) {
                view.findViewById(R.id.LLShape).setVisibility(View.VISIBLE);
                view.findViewById(R.id.LLCustomTextIcon).setVisibility(View.VISIBLE);
            }
            else if (type == ControlElement.Type.BUTTON) {
                view.findViewById(R.id.LLShape).setVisibility(View.VISIBLE);
                view.findViewById(R.id.CBToggleSwitch).setVisibility(View.VISIBLE);
                view.findViewById(R.id.CBTurbo).setVisibility(View.VISIBLE);
                view.findViewById(R.id.LLCustomTextIcon).setVisibility(View.VISIBLE);
            }
            else if (type == ControlElement.Type.RANGE_BUTTON) {
                view.findViewById(R.id.LLRangeOptions).setVisibility(View.VISIBLE);
            }

            loadBindingSpinners(element, view);
        };

        loadTypeSpinner(element, view.findViewById(R.id.SType), updateLayout);
        loadShapeSpinner(element, view.findViewById(R.id.SShape));
        loadRangeSpinner(element, view.findViewById(R.id.SRange));

        RadioGroup rgOrientation = view.findViewById(R.id.RGOrientation);
        rgOrientation.check(element.getOrientation() == 1 ? R.id.RBVertical : R.id.RBHorizontal);
        rgOrientation.setOnCheckedChangeListener((group, checkedId) -> {
            element.setOrientation((byte)(checkedId == R.id.RBVertical ? 1 : 0));
            profile.save();
            inputControlsView.invalidate();
        });

        NumberPicker npColumns = view.findViewById(R.id.NPColumns);
        npColumns.setValue(element.getBindingCount());
        npColumns.setOnValueChangeListener((numberPicker, value) -> {
            element.setBindingCount(value);
            profile.save();
            inputControlsView.invalidate();
        });

        final TextView tvScale = view.findViewById(R.id.TVScale);
        SeekBar sbScale = view.findViewById(R.id.SBScale);
        sbScale.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                tvScale.setText(progress+"%");
                if (fromUser) {
                    progress = (int)Mathf.roundTo(progress, 5);
                    seekBar.setProgress(progress);
                    element.setScale(progress / 100.0f);
                    profile.save();
                    inputControlsView.invalidate();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        sbScale.setProgress(Math.round(element.getScale() * 100));
        tvScale.setText(sbScale.getProgress() + "%");

        CheckBox cbToggleSwitch = view.findViewById(R.id.CBToggleSwitch);
        cbToggleSwitch.setChecked(element.isToggleSwitch());
        cbToggleSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            element.setToggleSwitch(isChecked);
            profile.save();
        });

        CheckBox cbTurbo = view.findViewById(R.id.CBTurbo);
        cbTurbo.setChecked(element.isTurbo());
        cbTurbo.setOnCheckedChangeListener((buttonView, isChecked) -> {
            element.setTurbo(isChecked);
            profile.save();
        });

        final TextView tvOpacity = view.findViewById(R.id.TVOpacity);
        SeekBar sbOpacity = view.findViewById(R.id.SBOpacity);
        sbOpacity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                tvOpacity.setText(progress+"%");
                if (fromUser) {
                    element.setOpacity(progress / 100f);
                    profile.save();
                    inputControlsView.invalidate();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        sbOpacity.setProgress(Math.round(element.getOpacity() * 100));
        tvOpacity.setText(sbOpacity.getProgress() + "%");

        final LinearLayout llColorList = view.findViewById(R.id.LLColorList);
        loadColorSwatches(llColorList, element.getCustomColor(), color -> {
            element.setCustomColor(color);
            profile.save();
            inputControlsView.invalidate();
        });

        CheckBox cbMouseMoveMode = view.findViewById(R.id.CBMouseMoveMode);
        cbMouseMoveMode.setChecked(element.isMouseMoveMode());
        cbMouseMoveMode.setOnCheckedChangeListener((buttonView, isChecked) -> {
            element.setMouseMoveMode(isChecked);
            profile.save();
            inputControlsView.invalidate();
        });

        final EditText etCustomText = view.findViewById(R.id.ETCustomText);
        EditorChoices.styleTextField(etCustomText);
        etCustomText.setText(element.getText());

        RecyclerView grid = view.findViewById(R.id.LLIconList);
        ControlIcons.bind(this, grid, getCustomIconsDir(), inputControlsView, element,
                id -> pickIcon(element, id, false));
        view.findViewById(R.id.BTRemoveIcon).setOnClickListener(v -> {
            element.setCustomIconPath(null);
            element.setIconId(0);
            grid.getAdapter().notifyDataSetChanged();
            profile.save();
            inputControlsView.invalidate();
        });
        view.findViewById(R.id.BTBrowseIcon).setOnClickListener(v -> pickIcon(element, -1, false));
        view.findViewById(R.id.BTIconZip).setOnClickListener(v -> pickIcon(element, -1, true));

        updateLayout.run();
        styleSlider(sbScale, tvScale);
        styleSlider(sbOpacity, tvOpacity);

        settingsPanel = showEditorPanel(anchorView, view, 340);
        settingsPanel.setOnDismissListener(() -> {
            settingsPanel = null;
            grid.setAdapter(null);
            element.setText(etCustomText.getText().toString().trim());
            profile.save();
            inputControlsView.invalidate();
        });
    }

    private interface OnColorSelectedListener {
        void onColorSelected(int color);
    }

    private static final int SWATCHES_PER_ROW = 8;

    private static final int[] PALETTE_COLORS = {
        0, 0xffffffff, 0xffdddddd, 0xffaaaaaa, 0xff777777, 0xff444444, 0xff222222, 0xff000000,
        0xffff3b30, 0xffff6961, 0xffff453a, 0xffcc0000, 0xff800000, 0xff4d0000, 0xffff8080, 0xffffb3b3,
        0xffff9500, 0xffff6000, 0xfffe9f0d, 0xffffcc00, 0xffffd60a, 0xffffea00, 0xffffb347, 0xffffdca5,
        0xff34c759, 0xff30d158, 0xff4cd964, 0xff00b050, 0xff2e8b57, 0xff006400, 0xffa8e6cf, 0xffd4edda,
        0xff5ac8fa, 0xff32ade6, 0xff00b4d8, 0xff0096c7, 0xff00758a, 0xff004c5a, 0xffb2ebf2, 0xffe0f7fa,
        0xff007aff, 0xff0a84ff, 0xff2184ff, 0xff1a56db, 0xff003f8f, 0xff001a66, 0xffbed6f8, 0xffdce9ff,
        0xffaf52de, 0xffbf5af2, 0xff9b59b6, 0xff6e3fa3, 0xff4a0e8f, 0xff2d0066, 0xffd7b4f3, 0xffede0f8,
        0xffff2d92, 0xffff375f, 0xffff6ab0, 0xffe91e8c, 0xffad1457, 0xff6a0032, 0xffffb3d9, 0xffffdcef,
    };

    private void loadColorSwatches(final LinearLayout parent, int selectedColor, final OnColorSelectedListener listener) {
        parent.removeAllViews();
        int size = (int)UnitUtils.dpToPx(26);
        int margin = (int)UnitUtils.dpToPx(2);
        int strokeWidth = (int)UnitUtils.dpToPx(2);

        final List<View> allSwatches = new ArrayList<>();

        for (int rowStart = 0; rowStart < PALETTE_COLORS.length; rowStart += SWATCHES_PER_ROW) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            parent.addView(row);

            int rowEnd = Math.min(rowStart + SWATCHES_PER_ROW, PALETTE_COLORS.length);
            for (int ci = rowStart; ci < rowEnd; ci++) {
                final int color = PALETTE_COLORS[ci];
                final View swatch = new View(this);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(size, size);
                params.setMargins(margin, margin, margin, margin);
                swatch.setLayoutParams(params);
                swatch.setTag(color);
                boolean isSelected = color == selectedColor;
                swatch.setSelected(isSelected);

                GradientDrawable bg = new GradientDrawable();
                bg.setShape(GradientDrawable.OVAL);
                bg.setColor(color != 0 ? color : 0xffffffff);
                bg.setStroke(isSelected ? strokeWidth : 0, 0xffffffff);
                swatch.setBackground(bg);

                swatch.setOnClickListener(v -> {
                    for (View s : allSwatches) {
                        s.setSelected(false);
                        ((GradientDrawable)s.getBackground()).setStroke(0, 0xffffffff);
                    }
                    swatch.setSelected(true);
                    ((GradientDrawable)swatch.getBackground()).setStroke(strokeWidth, 0xffffffff);
                    listener.onColorSelected(color);
                });

                allSwatches.add(swatch);
                row.addView(swatch);
            }
        }
    }

    private void loadTypeSpinner(final ControlElement element, Spinner spinner, Runnable callback) {
        EditorChoices.install(spinner, getResources().getStringArray(R.array.editor_types));
        spinner.setSelection(element.getType().ordinal(), false);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position == element.getType().ordinal()) { callback.run(); return; }
                element.setType(ControlElement.Type.values()[position]);
                profile.save();
                callback.run();
                inputControlsView.invalidate();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void loadShapeSpinner(final ControlElement element, Spinner spinner) {
        EditorChoices.install(spinner, getResources().getStringArray(R.array.editor_shapes));
        spinner.setSelection(element.getShape().ordinal(), false);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                element.setShape(ControlElement.Shape.values()[position]);
                profile.save();
                inputControlsView.invalidate();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void saveLayout(ControlElement element, View view, int mode, int[] ids) {
        element.layoutMode = mode;
        element.layoutIds = ids;
        profile.save();
        loadBindingSpinners(element, view);
        inputControlsView.invalidate();
    }

    private void loadBindingSpinners(ControlElement element, View view) {
        LinearLayout container = view.findViewById(R.id.LLBindings);
        container.removeAllViews();

        ControlElement.Type type = element.getType();
        if (type == ControlElement.Type.LAYOUT) {
            android.widget.Button button = new android.widget.Button(this);
            String[] modes = {UiStrings.get(R.string.layout_jump), UiStrings.get(R.string.layout_cycle),
                    UiStrings.get(R.string.layout_hold), UiStrings.get(R.string.layout_back)};
            java.util.List<ControlsProfile> list = new java.util.ArrayList<>(new InputControlsManager(this).getProfiles(true));
            list.removeIf(p -> p.id == profile.id);
            String[] names = new String[list.size()];
            boolean[] checked = new boolean[list.size()];
            StringBuilder label = new StringBuilder(modes[Math.max(0, Math.min(3, element.layoutMode))]);
            for (int i = 0; i < list.size(); i++) {
                ControlsProfile p = list.get(i);
                names[i] = p.getName();
                for (int id : element.layoutIds) if (p.id == id) {
                    checked[i] = true;
                    label.append(" · ").append(p.getName());
                }
            }
            button.setText(label);
            container.addView(button);
            com.winlator.cmod.ui.theme.AccentButtons.filled(button);
            button.setAllCaps(false);
            button.setOnClickListener(v -> EditorChoices.show(this, UiStrings.get(R.string.layout_switch),
                    modes, null, false, choice -> {
                        int mode = choice[0];
                        if (mode == ControlElement.BACK) {
                            saveLayout(element, view, mode, new int[0]);
                        } else if (names.length == 0) {
                            AppUtils.showToast(this, R.string.layout_missing);
                        } else {
                            EditorChoices.show(this, modes[mode], names, checked, mode == ControlElement.CYCLE, indices -> {
                                int[] ids = new int[indices.length];
                                for (int i = 0; i < indices.length; i++) ids[i] = list.get(indices[i]).id;
                                saveLayout(element, view, mode, ids);
                            });
                        }
                    }));
        }
        else if (type == ControlElement.Type.BUTTON) {
            loadBindingSpinner(element, container, 0, R.string.binding);
            loadBindingSpinner(element, container, 1, R.string.binding_secondary);
        }
        else if (type == ControlElement.Type.D_PAD || type == ControlElement.Type.STICK || type == ControlElement.Type.TRACKPAD) {
            loadBindingSpinner(element, container, 0, R.string.binding_up);
            loadBindingSpinner(element, container, 1, R.string.binding_right);
            loadBindingSpinner(element, container, 2, R.string.binding_down);
            loadBindingSpinner(element, container, 3, R.string.binding_left);
        }
    }

    private void loadBindingSpinner(final ControlElement element, LinearLayout container, final int index, int titleResId) {
        View view = LayoutInflater.from(this).inflate(R.layout.binding_field, container, false);
        ((TextView)view.findViewById(R.id.TVTitle)).setText(titleResId);
        final Spinner sBindingType = view.findViewById(R.id.SBindingType);
        final Spinner sBinding = view.findViewById(R.id.SBinding);

        EditorChoices.install(sBindingType, getResources().getStringArray(R.array.editor_devices));
        Runnable update = () -> {
            String[] bindingEntries = null;
            switch (sBindingType.getSelectedItemPosition()) {
                case 0: bindingEntries = Binding.keyboardBindingLabels(); break;
                case 1: bindingEntries = Binding.mouseBindingLabels(); break;
                case 2: bindingEntries = Binding.gamepadBindingLabels(); break;
            }
            EditorChoices.install(sBinding, bindingEntries);
            AppUtils.setSpinnerSelectionFromValue(sBinding, element.getBindingAt(index).toString());
        };

        sBindingType.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) { update.run(); }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        Binding selectedBinding = element.getBindingAt(index);
        if (selectedBinding.isKeyboard()) sBindingType.setSelection(0, false);
        else if (selectedBinding.isMouse()) sBindingType.setSelection(1, false);
        else if (selectedBinding.isGamepad()) sBindingType.setSelection(2, false);

        sBinding.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                Binding binding = Binding.NONE;
                switch (sBindingType.getSelectedItemPosition()) {
                    case 0: binding = Binding.keyboardBindingValues()[position]; break;
                    case 1: binding = Binding.mouseBindingValues()[position]; break;
                    case 2: binding = Binding.gamepadBindingValues()[position]; break;
                }
                if (binding != element.getBindingAt(index)) {
                    element.setBindingAt(index, binding);
                    profile.save();
                    inputControlsView.invalidate();
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        update.run();
        container.addView(view);
    }

    private void loadRangeSpinner(final ControlElement element, Spinner spinner) {
        EditorChoices.install(spinner, getResources().getStringArray(R.array.editor_ranges));
        spinner.setSelection(element.getRange().ordinal(), false);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                element.setRange(ControlElement.Range.values()[position]);
                profile.save();
                inputControlsView.invalidate();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private Bitmap loadAndScaleBitmap(String path) {
        final int MAX_DIM = 256;
        Bitmap bmp = null;
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, opts);
            if (opts.outWidth <= 0 || opts.outHeight <= 0) {
                Log.w("Icons", "Cannot decode dimensions of " + path + " — file may be empty, corrupt, or not a supported image format");
                return null;
            }
            if (opts.outWidth <= MAX_DIM && opts.outHeight <= MAX_DIM) {
                bmp = BitmapFactory.decodeFile(path);
            } else {
                int sampleSize = 1;
                int w = opts.outWidth, h = opts.outHeight;
                while (w / 2 >= MAX_DIM || h / 2 >= MAX_DIM) { sampleSize *= 2; w /= 2; h /= 2; }
                opts = new BitmapFactory.Options();
                opts.inSampleSize = sampleSize;
                Bitmap sampled = BitmapFactory.decodeFile(path, opts);
                if (sampled == null) {
                    Log.w("Icons", "Failed to decode " + path + " even with sample size " + sampleSize);
                    return null;
                }
                float scale = Math.min((float) MAX_DIM / sampled.getWidth(), (float) MAX_DIM / sampled.getHeight());
                bmp = Bitmap.createScaledBitmap(sampled, (int)(sampled.getWidth() * scale), (int)(sampled.getHeight() * scale), true);
                if (sampled != bmp) sampled.recycle();
                Log.i("Icons", "Auto-scaled " + new File(path).getName() +
                    " from " + opts.outWidth + "x" + opts.outHeight + " to " + bmp.getWidth() + "x" + bmp.getHeight());
            }
        } catch (Exception e) {
            Log.e("Icons", "Exception loading " + path + ": " + e.getMessage());
        }
        if (bmp == null) Log.w("Icons", "Final decode returned null for " + path);
        return bmp;
    }

    private void pickIcon(ControlElement element, int overrideId, boolean archive) {
        pendingIconElement = element;
        pendingBuiltinOverrideId = overrideId;
        if (settingsPanel != null) settingsPanel.dismiss();
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(archive ? "application/zip" : "image/*");
        if (archive) intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed"});
        startActivityForResult(intent, archive ? PICK_ICON_ZIP : PICK_ICON_REQUEST);
    }

    private void reopenSettings() {
        if (lastSettingsAnchor != null && lastSettingsAnchor.isAttachedToWindow()
                && inputControlsView.getSelectedElement() != null && settingsPanel == null) {
            showControlElementSettings(lastSettingsAnchor);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_ICON_REQUEST && requestCode != PICK_ICON_ZIP) return;
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            pendingIconElement = null;
            pendingBuiltinOverrideId = -1;
            reopenSettings();
            return;
        }
        if (requestCode == PICK_ICON_ZIP) {
            pendingIconElement = null;
            ControlIcons.importZip(this, data.getData(), getCustomIconsDir(), this::reopenSettings);
            return;
        }
        if (requestCode == PICK_ICON_REQUEST && resultCode == Activity.RESULT_OK
                && data != null) {
            Uri uri = data.getData();
            try {
                File iconsDir = getCustomIconsDir();
                if (!iconsDir.exists()) iconsDir.mkdirs();

                File dest;
                if (pendingBuiltinOverrideId >= 0) {
                    dest = getBuiltinOverridePath(pendingBuiltinOverrideId);
                    pendingBuiltinOverrideId = -1;
                } else {
                    dest = new File(iconsDir, "icon_" + System.currentTimeMillis() + ".png");
                }

                try (InputStream in = getContentResolver().openInputStream(uri);
                     java.io.FileOutputStream out = new java.io.FileOutputStream(dest)) {
                    byte[] buf = new byte[4096];
                    int len;
                    while ((len = in.read(buf)) > 0) out.write(buf, 0, len);
                }

                Bitmap loaded = loadAndScaleBitmap(dest.getAbsolutePath());
                if (loaded == null) {
                    dest.delete();
                    Log.w("Icons", "Picked file is not a valid image or could not be decoded: " + uri);
                    AppUtils.showToast(this, R.string.unable_to_set_icon);
                    pendingIconElement = null;
                    return;
                }
                if (loaded.getWidth() != -1) {
                    try (java.io.FileOutputStream fos = new java.io.FileOutputStream(dest)) {
                        loaded.compress(Bitmap.CompressFormat.PNG, 100, fos);
                    }
                }
                loaded.recycle();

                inputControlsView.invalidateIconCache();

                if (pendingIconElement != null) {
                    pendingIconElement.setCustomIconPath(dest.getAbsolutePath());
                    pendingIconElement.setIconId(0);
                    pendingIconElement = null;
                    profile.save();
                }
                inputControlsView.invalidate();

                if (lastSettingsAnchor != null) {
                    new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                            this::reopenSettings, 150);
                }
            } catch (Exception e) {
                Log.e("Icons", "Error saving picked icon: " + e.getMessage());
                pendingIconElement = null;
                pendingBuiltinOverrideId = -1;
                AppUtils.showToast(this, R.string.unable_to_set_icon);
            }
        }
    }

    @Override
    public void onBackPressed() {
        super.onBackPressed();
        overridePendingTransition(R.anim.slide_in_down, R.anim.slide_out_up);
    }
}
