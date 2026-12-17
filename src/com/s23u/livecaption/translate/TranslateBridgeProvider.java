package com.s23u.livecaption.translate;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;
import android.os.ResultReceiver;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

public final class TranslateBridgeProvider extends ContentProvider {
    public static final String AUTHORITY = "com.s23u.livecaption.translate.provider";
    public static final Uri CONTENT_URI = Uri.parse("content://" + AUTHORITY);

    public static final String METHOD_GET_CONFIG = "get_config";
    public static final String METHOD_TOGGLE_ENABLED = "toggle_enabled";
    public static final String METHOD_TRANSLATE = "translate";
    public static final String METHOD_CLEAR_CACHE = "clear_cache";

    public static final String EXTRA_TEXT = "text";
    public static final String EXTRA_OK = "ok";
    public static final String EXTRA_ASYNC = "async";
    public static final String EXTRA_RESULT_RECEIVER = "result_receiver";
    public static final String EXTRA_TRANSLATED = "translated";
    public static final String EXTRA_ENGINE_USED = "engine_used";
    public static final String EXTRA_LATENCY_MS = "latency_ms";
    public static final String EXTRA_ERROR = "error";

    private static final Set<String> ALLOWED_CALLER_PACKAGES = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "com.google.android.as",
                    "com.android.systemui",
                    "com.s23u.livecaption.translate"
            )));

    private static final ExecutorService TRANSLATE_EXEC = Executors.newFixedThreadPool(4, new ThreadFactory() {
        private final AtomicInteger seq = new AtomicInteger(1);

        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "lct-translate-worker-" + seq.getAndIncrement());
            t.setDaemon(true);
            return t;
        }
    });

    @Override
    public boolean onCreate() {
        return true;
    }

    private static boolean isCallerAuthorized(Context context) {
        int callingUid = Binder.getCallingUid();
        if (callingUid == Process.myUid()
                || callingUid == Process.ROOT_UID
                || callingUid == Process.SYSTEM_UID
                || callingUid == Process.SHELL_UID) {
            return true;
        }
        PackageManager pm = context.getPackageManager();
        if (pm == null) {
            return false;
        }
        String[] pkgs = pm.getPackagesForUid(callingUid);
        if (pkgs == null) {
            return false;
        }
        for (String pkg : pkgs) {
            if (ALLOWED_CALLER_PACKAGES.contains(pkg)) {
                return true;
            }
        }
        return false;
    }

    private static Bundle errorBundle(String message) {
        Bundle out = new Bundle();
        out.putBoolean(EXTRA_OK, false);
        out.putString(EXTRA_ERROR, message);
        return out;
    }

    private static Bundle toResultBundle(TranslationEngine.Result res) {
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

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Context context = getContext();
        if (context == null) {
            return errorBundle("Context is null");
        }
        if (!isCallerAuthorized(context)) {
            throw new SecurityException("Unauthorized caller UID: " + Binder.getCallingUid());
        }

        final Context appContext = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;

        if (METHOD_GET_CONFIG.equals(method)) {
            long token = Binder.clearCallingIdentity();
            try {
                return PrefsStore.toBundle(appContext);
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        if (METHOD_TOGGLE_ENABLED.equals(method)) {
            long token = Binder.clearCallingIdentity();
            try {
                return PrefsStore.toggleEnabled(appContext);
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        if (METHOD_CLEAR_CACHE.equals(method)) {
            long token = Binder.clearCallingIdentity();
            try {
                TranslationEngine.clearCache();
                Bundle out = new Bundle();
                out.putBoolean(EXTRA_OK, true);
                return out;
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        if (METHOD_TRANSLATE.equals(method)) {
            final String text = extras != null ? extras.getString(EXTRA_TEXT, arg) : arg;
            final ResultReceiver receiver = extras != null
                    ? extras.getParcelable(EXTRA_RESULT_RECEIVER, ResultReceiver.class)
                    : null;
            final long token = Binder.clearCallingIdentity();
            try {
                final String src = extras != null && extras.containsKey(PrefsStore.KEY_SOURCE_LANG)
                        ? extras.getString(PrefsStore.KEY_SOURCE_LANG)
                        : PrefsStore.getSourceLang(appContext);
                final String tgt = extras != null && extras.containsKey(PrefsStore.KEY_TARGET_LANG)
                        ? extras.getString(PrefsStore.KEY_TARGET_LANG)
                        : PrefsStore.getTargetLang(appContext);
                final String eng = extras != null && extras.containsKey(PrefsStore.KEY_ENGINE)
                        ? extras.getString(PrefsStore.KEY_ENGINE)
                        : PrefsStore.getEngine(appContext);

                if (receiver != null) {
                    // Truly non-blocking: release Binder thread immediately and push result via ResultReceiver.
                    TRANSLATE_EXEC.execute(() -> {
                        Bundle resultBundle;
                        try {
                            resultBundle = toResultBundle(TranslationEngine.translate(appContext, text, src, tgt, eng));
                        } catch (Throwable t) {
                            resultBundle = errorBundle("Translation failed: " + t);
                        }
                        try {
                            receiver.send(resultBundle.getBoolean(EXTRA_OK, false) ? 0 : -1, resultBundle);
                        } catch (Throwable ignored) {
                        }
                    });
                    Bundle ack = new Bundle();
                    ack.putBoolean(EXTRA_OK, true);
                    ack.putBoolean(EXTRA_ASYNC, true);
                    return ack;
                }

                // Synchronous fallback only when caller omits EXTRA_RESULT_RECEIVER.
                return toResultBundle(TranslationEngine.translate(appContext, text, src, tgt, eng));
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        return errorBundle("Unknown method: " + method);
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
