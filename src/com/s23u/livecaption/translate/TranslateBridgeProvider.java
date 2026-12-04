package com.s23u.livecaption.translate;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

public final class TranslateBridgeProvider extends ContentProvider {
    public static final String AUTHORITY = "com.s23u.livecaption.translate.provider";
    public static final Uri CONTENT_URI = Uri.parse("content://" + AUTHORITY);

    public static final String METHOD_GET_CONFIG = "get_config";
    public static final String METHOD_TOGGLE_ENABLED = "toggle_enabled";
    public static final String METHOD_TRANSLATE = "translate";
    public static final String METHOD_CLEAR_CACHE = "clear_cache";

    public static final String EXTRA_TEXT = "text";
    public static final String EXTRA_OK = "ok";
    public static final String EXTRA_TRANSLATED = "translated";
    public static final String EXTRA_ENGINE_USED = "engine_used";
    public static final String EXTRA_LATENCY_MS = "latency_ms";
    public static final String EXTRA_ERROR = "error";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Context context = getContext();
        if (context == null) {
            Bundle err = new Bundle();
            err.putBoolean(EXTRA_OK, false);
            err.putString(EXTRA_ERROR, "Context is null");
            return err;
        }

        if (METHOD_GET_CONFIG.equals(method)) {
            return PrefsStore.toBundle(context);
        }

        if (METHOD_TOGGLE_ENABLED.equals(method)) {
            return PrefsStore.toggleEnabled(context);
        }

        if (METHOD_CLEAR_CACHE.equals(method)) {
            TranslationEngine.clearCache();
            Bundle out = new Bundle();
            out.putBoolean(EXTRA_OK, true);
            return out;
        }

        if (METHOD_TRANSLATE.equals(method)) {
            String text = extras != null ? extras.getString(EXTRA_TEXT, arg) : arg;
            String src = extras != null && extras.containsKey(PrefsStore.KEY_SOURCE_LANG)
                    ? extras.getString(PrefsStore.KEY_SOURCE_LANG)
                    : PrefsStore.getSourceLang(context);
            String tgt = extras != null && extras.containsKey(PrefsStore.KEY_TARGET_LANG)
                    ? extras.getString(PrefsStore.KEY_TARGET_LANG)
                    : PrefsStore.getTargetLang(context);
            String eng = extras != null && extras.containsKey(PrefsStore.KEY_ENGINE)
                    ? extras.getString(PrefsStore.KEY_ENGINE)
                    : PrefsStore.getEngine(context);

            TranslationEngine.Result res = TranslationEngine.translate(context, text, src, tgt, eng);
            Bundle out = new Bundle();
            out.putBoolean(EXTRA_OK, res.ok);
            out.putString(EXTRA_TRANSLATED, res.translated);
            out.putString(EXTRA_ENGINE_USED, res.engineUsed);
            out.putLong(EXTRA_LATENCY_MS, res.latencyMs);
            if (res.error != null) {
                out.putString(EXTRA_ERROR, res.error);
            }
            return out;
        }

        Bundle out = new Bundle();
        out.putBoolean(EXTRA_OK, false);
        out.putString(EXTRA_ERROR, "Unknown method: " + method);
        return out;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
