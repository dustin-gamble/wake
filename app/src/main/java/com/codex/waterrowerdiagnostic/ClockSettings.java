package com.codex.waterrowerdiagnostic;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.text.format.DateFormat;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextClock;
import java.util.TimeZone;
import android.view.View;
import android.view.ViewGroup;

public class ClockSettings {
    private static final String PREFS_NAME = "diagnostic-settings";
    private static final String PREF_TIMEZONE = "clock-timezone";
    private static final String PREF_24HOUR = "clock-24hour";

    public static TextClock createClock(Context context, float sp) {
        TextClock c = new TextClock(context);
        applySettings(context, c);

        c.setTextSize(sp);
        c.setTypeface(Typeface.DEFAULT_BOLD);
        c.setLetterSpacing(0.04f);
        c.setTextColor(context.getResources().getColor(R.color.text_primary));
        c.setPadding(dp(context, 16), dp(context, 4), dp(context, 16), dp(context, 4));
        c.setSingleLine(true);
        return c;
    }

    public static void refreshClocks(Context context, View view) {
        if (view instanceof TextClock) {
            applySettings(context, (TextClock) view);
        } else if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                refreshClocks(context, group.getChildAt(i));
            }
        }
    }

    public static void showDialog(Context context, Runnable onSave) {
        SharedPreferences prefs =
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);

        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(40, 40, 40, 40);

        CheckBox hour24Check = new CheckBox(context);
        hour24Check.setText("Use 24-hour clock");
        hour24Check.setChecked(
                prefs.getBoolean(PREF_24HOUR, DateFormat.is24HourFormat(context)));
        layout.addView(hour24Check);

        Spinner tzSpinner = new Spinner(context);
        String[] timeZones = TimeZone.getAvailableIDs();
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                context, android.R.layout.simple_spinner_item, timeZones);
        tzSpinner.setAdapter(adapter);

        String currentTimeZone =
                prefs.getString(PREF_TIMEZONE, TimeZone.getDefault().getID());
        for (int i = 0; i < timeZones.length; i++) {
            if (timeZones[i].equals(currentTimeZone)) {
                tzSpinner.setSelection(i);
                break;
            }
        }
        layout.addView(tzSpinner);

        new AlertDialog.Builder(context)
                .setTitle("Clock Settings")
                .setView(layout)
                .setPositiveButton("Save", (dialog, which) -> {
                    saveClockSettings(
                            context,
                            (String) tzSpinner.getSelectedItem(),
                            hour24Check.isChecked());
                    if (onSave != null) {
                        onSave.run();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static void saveClockSettings(
            Context context, String timeZoneId, boolean use24Hour) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(PREF_TIMEZONE, timeZoneId)
                .putBoolean(PREF_24HOUR, use24Hour)
                .apply();
    }

    public static void applySettings(Context context, TextClock clock) {
        SharedPreferences prefs =
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);

        String timeZone = prefs.getString(
                PREF_TIMEZONE, TimeZone.getDefault().getID());
        boolean use24Hour = prefs.getBoolean(
                PREF_24HOUR, DateFormat.is24HourFormat(context));

        String format = use24Hour ? "HH:mm" : "h:mm a zz";
        clock.setTimeZone(timeZone);
        clock.setFormat24Hour(format);
        clock.setFormat12Hour(format);
    }

    private static int dp(Context context, int value) {
        return Math.round(value
                * context.getResources().getDisplayMetrics().density);
    }
}