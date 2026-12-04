package com.s23u.livecaption.translate;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;

import java.util.Locale;

public final class PrefsStore {
    public static final String PREFS_NAME = "live_caption_translate_prefs";

    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_APP_LANG = "app_lang";
    public static final String KEY_SOURCE_LANG = "source_lang";
    public static final String KEY_TARGET_LANG = "target_lang";
    public static final String KEY_ENGINE = "engine";
    public static final String KEY_DISPLAY_MODE = "display_mode";
    public static final String KEY_SHOW_OVERLAY_CHIP = "show_overlay_chip";
    public static final String KEY_HIDE_DELAY_SEC = "hide_delay_sec";

    public static final int DEFAULT_HIDE_DELAY_SEC = 5;

    public static final String APP_LANG_SYSTEM = "system";
    public static final String APP_LANG_EN = "en";
    public static final String APP_LANG_TR = "tr";

    public static final String ENGINE_AUTO = "auto";
    public static final String ENGINE_ONLINE = "online";
    public static final String ENGINE_OFFLINE = "offline";

    public static final String MODE_TRANSLATED_ONLY = "translated_only";
    public static final String MODE_DUAL = "dual";

    private PrefsStore() {
    }

    public static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(Context context) {
        return prefs(context).getBoolean(KEY_ENABLED, true);
    }

    public static void setEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).commit();
    }

    public static String getAppLang(Context context) {
        return prefs(context).getString(KEY_APP_LANG, APP_LANG_SYSTEM);
    }

    public static void setAppLang(Context context, String lang) {
        prefs(context).edit().putString(KEY_APP_LANG, lang == null ? APP_LANG_SYSTEM : lang).commit();
    }

    public static String getSourceLang(Context context) {
        return prefs(context).getString(KEY_SOURCE_LANG, "auto");
    }

    public static void setSourceLang(Context context, String lang) {
        prefs(context).edit().putString(KEY_SOURCE_LANG, lang == null ? "auto" : lang).commit();
    }

    public static String getTargetLang(Context context) {
        String def = "tr".equalsIgnoreCase(Locale.getDefault().getLanguage()) ? "tr" : "en";
        return prefs(context).getString(KEY_TARGET_LANG, def);
    }

    public static void setTargetLang(Context context, String lang) {
        prefs(context).edit().putString(KEY_TARGET_LANG, lang == null ? "tr" : lang).commit();
    }

    public static String getEngine(Context context) {
        return prefs(context).getString(KEY_ENGINE, ENGINE_AUTO);
    }

    public static void setEngine(Context context, String engine) {
        prefs(context).edit().putString(KEY_ENGINE, engine == null ? ENGINE_AUTO : engine).commit();
    }

    public static String getDisplayMode(Context context) {
        return prefs(context).getString(KEY_DISPLAY_MODE, MODE_TRANSLATED_ONLY);
    }

    public static void setDisplayMode(Context context, String mode) {
        prefs(context).edit().putString(KEY_DISPLAY_MODE, mode == null ? MODE_TRANSLATED_ONLY : mode).commit();
    }

    public static boolean isShowOverlayChip(Context context) {
        return prefs(context).getBoolean(KEY_SHOW_OVERLAY_CHIP, true);
    }

    public static void setShowOverlayChip(Context context, boolean show) {
        prefs(context).edit().putBoolean(KEY_SHOW_OVERLAY_CHIP, show).commit();
    }

    public static int getHideDelaySec(Context context) {
        int val = prefs(context).getInt(KEY_HIDE_DELAY_SEC, DEFAULT_HIDE_DELAY_SEC);
        return Math.max(0, Math.min(15, val));
    }

    public static void setHideDelaySec(Context context, int sec) {
        int clamped = Math.max(0, Math.min(15, sec));
        prefs(context).edit().putInt(KEY_HIDE_DELAY_SEC, clamped).commit();
    }

    public static Bundle toBundle(Context context) {
        Bundle b = new Bundle();
        b.putBoolean(KEY_ENABLED, isEnabled(context));
        b.putString(KEY_APP_LANG, getAppLang(context));
        b.putString(KEY_SOURCE_LANG, getSourceLang(context));
        b.putString(KEY_TARGET_LANG, getTargetLang(context));
        b.putString(KEY_ENGINE, getEngine(context));
        b.putString(KEY_DISPLAY_MODE, getDisplayMode(context));
        b.putBoolean(KEY_SHOW_OVERLAY_CHIP, isShowOverlayChip(context));
        b.putInt(KEY_HIDE_DELAY_SEC, getHideDelaySec(context));
        return b;
    }

    public static Bundle toggleEnabled(Context context) {
        boolean next = !isEnabled(context);
        setEnabled(context, next);
        return toBundle(context);
    }
}
