package com.s23u.livecaption.translate;

import android.app.Activity;
import android.content.ContentProvider;
import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcel;
import android.os.ResultReceiver;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewPropertyAnimator;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class HookEntry implements IXposedHookLoadPackage {
    private static final String TAG = "[LiveCaptionTranslate] ";
    private static final String TARGET_PKG = "com.google.android.as";
    private static final String SYSTEM_FRAMEWORK_PKG = "android";
    private static final String AMS_CLASS = "com.android.server.am.ActivityManagerService";
    private static final String SYSTEMUI_PKG = "com.android.systemui";
    private static final String MODULE_PKG = "com.s23u.livecaption.translate";
    private static final String SETTINGS_ACT = "com.google.android.apps.miphone.aiai.captions.settingsui.settingsactivity.CaptionsSettingsActivity";
    private static final String PLUGINLOCK_PROVIDER_CLASS = "com.android.systemui.pluginlock.PluginLockProvider";
    private static final Uri RELAY_URI = Uri.parse("content://com.android.systemui.pluginlock.provider");
    private static final String RELAY_METHOD = "com.s23u.lct.RELAY";
    private static final String EXTRA_RELAYED = "lct_relayed";

    private static final String CHIP_TAG = "lct_overlay_chip";
    private static final String SETTINGS_BTN_TAG = "lct_settings_btn";

    private static final ThreadLocal<Boolean> IN_HOOK = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static volatile Handler mainHandler;
    private static volatile ScheduledExecutorService workerExec;

    private static final int LOCAL_CACHE_MAX = 256;
    private static final Map<String, String> LOCAL_CACHE = Collections.synchronizedMap(
            new LinkedHashMap<String, String>(LOCAL_CACHE_MAX, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > LOCAL_CACHE_MAX;
                }
            });

    private static final WeakHashMap<TextView, CaptionState> STATES = new WeakHashMap<>();
    private static final WeakHashMap<View, WeakReference<TextView>> CAPTION_ROOTS = new WeakHashMap<>();
    private static final WeakHashMap<ViewPropertyAnimator, WeakReference<View>> ANIMATOR_TO_ROOT = new WeakHashMap<>();

    private static volatile int captionsTextId = 0;
    private static volatile int captionsMainContainerId = 0;
    private static volatile int captionsBoxId = 0;
    private static volatile int captionsScrollId = 0;
    private static volatile boolean idsResolved = false;

    private static volatile boolean cfgEnabled = true;
    private static volatile String cfgAppLang = PrefsStore.APP_LANG_SYSTEM;
    private static volatile String cfgSourceLang = "auto";
    private static volatile String cfgTargetLang = "tr";
    private static volatile String cfgEngine = PrefsStore.ENGINE_AUTO;
    private static volatile String cfgDisplayMode = PrefsStore.MODE_TRANSLATED_ONLY;
    private static volatile boolean cfgShowChip = true;
    private static volatile long cfgHideDelayMs = PrefsStore.DEFAULT_HIDE_DELAY_SEC * 1000L;
    private static volatile long lastConfigFetchMs = 0L;
    private static volatile boolean configLoadedOnce = false;
    private static volatile boolean directBlocked = false;
    private static volatile boolean relayUnavailable = false;
    private static volatile boolean loggedAmsAllowOnce = false;
    private static volatile long lastErrLogMs = 0L;
    private static volatile long lastTxLogMs = 0L;
    private static volatile long lastHoldLogMs = 0L;

    private static final int MAX_SEGMENTS_WINDOW = 6;
    private static final Pattern SENTENCE_SPLIT = Pattern.compile("(?<=[.!?\\u2026\\u3002\\uff1f\\uff01])\\s+");
    private static final Pattern SOUND_LABEL = Pattern.compile("^\\s*[\\[\\(][^\\]\\)]+[\\]\\)]\\s*$");

    private static final class CaptionState {
        volatile String lastRaw = "";
        volatile String lastTranslatedActiveRaw = "";
        volatile String lastTranslatedActiveText = "";
        volatile CharSequence lastRendered = null;
        volatile long lastTranslateStartMs = 0L;
        volatile long hideGraceUntilMs = 0L;
        volatile boolean dirty = false;
        volatile boolean forceImmediate = false;
        final AtomicBoolean inFlight = new AtomicBoolean(false);
        ScheduledFuture<?> pendingDebounce;
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (SYSTEM_FRAMEWORK_PKG.equals(lpparam.packageName) && SYSTEM_FRAMEWORK_PKG.equals(lpparam.processName)) {
            XposedBridge.log(TAG + "Loaded in system_server (" + lpparam.processName + ")");
            hookSystemServer(lpparam.classLoader);
            return;
        }
        if (SYSTEMUI_PKG.equals(lpparam.packageName)) {
            XposedBridge.log(TAG + "Loaded in " + lpparam.processName);
            hookSystemUiRelay(lpparam.classLoader);
            return;
        }
        if (!TARGET_PKG.equals(lpparam.packageName)) {
            return;
        }
        XposedBridge.log(TAG + "Loaded in " + lpparam.processName);

        hookCaptionTextView();
        hookCaptionHideGrace();
        hookCaptionsSettingsActivity(lpparam.classLoader);
    }

    private static void hookSystemServer(ClassLoader classLoader) {
        try {
            Class<?> amsCls = XposedHelpers.findClassIfExists(AMS_CLASS, classLoader);
            if (amsCls == null) {
                XposedBridge.log(TAG + "ActivityManagerService not found in system_server");
                return;
            }
            Set<XC_MethodHook.Unhook> hooks = XposedBridge.hookAllMethods(
                    amsCls,
                    "validateAssociationAllowedLocked",
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            Object[] args = param.args;
                            if (args == null || args.length < 2) {
                                return;
                            }
                            boolean hasTarget = false;
                            boolean hasModule = false;
                            for (Object arg : args) {
                                if (arg instanceof String) {
                                    if (TARGET_PKG.equals(arg)) {
                                        hasTarget = true;
                                    } else if (MODULE_PKG.equals(arg)) {
                                        hasModule = true;
                                    }
                                }
                            }
                            if (hasTarget && hasModule) {
                                param.setResult(Boolean.TRUE);
                                if (!loggedAmsAllowOnce) {
                                    loggedAmsAllowOnce = true;
                                    XposedBridge.log(TAG + "AMS.validateAssociationAllowedLocked allowed IPC between "
                                            + TARGET_PKG + " and " + MODULE_PKG);
                                }
                            }
                        }
                    });
            int count = hooks != null ? hooks.size() : 0;
            XposedBridge.log(TAG + "Hooked AMS.validateAssociationAllowedLocked (" + count + " method(s))");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hookSystemServer error: " + t);
        }
    }

    private static void hookSystemUiRelay(ClassLoader classLoader) {
        try {
            final XC_MethodHook relayHook = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!(param.thisObject instanceof ContentProvider)) {
                        return;
                    }
                    ContentProvider provider = (ContentProvider) param.thisObject;
                    if (!PLUGINLOCK_PROVIDER_CLASS.equals(provider.getClass().getName())) {
                        return;
                    }
                    Object[] args = param.args;
                    if (args == null || (args.length != 3 && args.length != 4)) {
                        return;
                    }
                    int offset = args.length == 4 ? 1 : 0;
                    if (!(args[offset] instanceof String)) {
                        return;
                    }
                    String method = (String) args[offset];
                    if (!RELAY_METHOD.equals(method)) {
                        return;
                    }
                    String op = args[offset + 1] instanceof String ? (String) args[offset + 1] : null;
                    Bundle extras = args[offset + 2] instanceof Bundle ? (Bundle) args[offset + 2] : null;

                    int callingUid = Binder.getCallingUid();
                    String callingPkg = null;
                    try {
                        callingPkg = provider.getCallingPackage();
                    } catch (Throwable ignored) {
                    }
                    boolean authorized = (callingUid == 0)
                            || (callingUid == 2000)
                            || TARGET_PKG.equals(callingPkg)
                            || MODULE_PKG.equals(callingPkg);
                    if (!authorized) {
                        Bundle denied = new Bundle();
                        denied.putBoolean(TranslateBridgeProvider.EXTRA_OK, false);
                        denied.putBoolean(EXTRA_RELAYED, true);
                        denied.putString(TranslateBridgeProvider.EXTRA_ERROR, "unauthorized: " + callingPkg);
                        param.setResult(denied);
                        return;
                    }

                    Context ctx = provider.getContext();
                    if (ctx == null) {
                        Bundle err = new Bundle();
                        err.putBoolean(TranslateBridgeProvider.EXTRA_OK, false);
                        err.putBoolean(EXTRA_RELAYED, true);
                        err.putString(TranslateBridgeProvider.EXTRA_ERROR, "SystemUI provider context is null");
                        param.setResult(err);
                        return;
                    }

                    long token = Binder.clearCallingIdentity();
                    try {
                        Bundle out = ctx.getContentResolver().call(
                                TranslateBridgeProvider.CONTENT_URI,
                                op != null ? op : TranslateBridgeProvider.METHOD_GET_CONFIG,
                                null,
                                extras);
                        if (out == null) {
                            out = new Bundle();
                            out.putBoolean(TranslateBridgeProvider.EXTRA_OK, false);
                            out.putString(TranslateBridgeProvider.EXTRA_ERROR, "Bridge returned null");
                        }
                        out.putBoolean(EXTRA_RELAYED, true);
                        param.setResult(out);
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "SystemUI relay error (" + op + "): " + t);
                        Bundle err = new Bundle();
                        err.putBoolean(TranslateBridgeProvider.EXTRA_OK, false);
                        err.putBoolean(EXTRA_RELAYED, true);
                        err.putString(TranslateBridgeProvider.EXTRA_ERROR, t.toString());
                        param.setResult(err);
                    } finally {
                        Binder.restoreCallingIdentity(token);
                    }
                }
            };

            int hookedCount = 0;
            Class<?> cls = XposedHelpers.findClassIfExists(PLUGINLOCK_PROVIDER_CLASS, classLoader);
            if (cls != null) {
                Set<XC_MethodHook.Unhook> hooks = XposedBridge.hookAllMethods(cls, "call", relayHook);
                hookedCount = hooks != null ? hooks.size() : 0;
            }
            if (hookedCount == 0) {
                XposedHelpers.findAndHookMethod(
                        ContentProvider.class,
                        "call",
                        String.class,
                        String.class,
                        String.class,
                        Bundle.class,
                        relayHook);
                hookedCount = 1;
            }
            XposedBridge.log(TAG + "Hooked PluginLockProvider.call (" + hookedCount + " method(s))");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hookSystemUiRelay error: " + t);
        }
    }

    private static void hookCaptionTextView() {
        try {
            XposedHelpers.findAndHookMethod(
                    TextView.class,
                    "setText",
                    CharSequence.class,
                    TextView.BufferType.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (Boolean.TRUE.equals(IN_HOOK.get())) {
                                return;
                            }
                            if (!(param.thisObject instanceof TextView)) {
                                return;
                            }
                            TextView tv = (TextView) param.thisObject;
                            if (!isCaptionsTextView(tv)) {
                                return;
                            }

                            CharSequence input = (CharSequence) param.args[0];
                            String rawText = input == null ? "" : input.toString();

                            CaptionState state;
                            synchronized (STATES) {
                                state = STATES.get(tv);
                                if (state == null) {
                                    state = new CaptionState();
                                    STATES.put(tv, state);
                                }
                                View root = tv.getRootView();
                                if (root != null) {
                                    CAPTION_ROOTS.put(root, new WeakReference<>(tv));
                                }
                            }

                            Context ctx = tv.getContext();
                            maybeRefreshConfigAsync(ctx, tv);
                            ensureOverlayChip(tv);

                            if (!cfgEnabled) {
                                state.lastRaw = rawText;
                                state.lastRendered = null;
                                state.hideGraceUntilMs = 0L;
                                cancelPending(state);
                                return;
                            }

                            if (rawText.trim().isEmpty()) {
                                cancelPending(state);
                                if (cfgHideDelayMs > 0L
                                        && System.currentTimeMillis() < state.hideGraceUntilMs
                                        && state.lastRendered != null) {
                                    param.args[0] = state.lastRendered;
                                } else {
                                    state.lastRaw = "";
                                    state.lastRendered = null;
                                }
                                return;
                            }

                            state.hideGraceUntilMs = 0L;
                            state.lastRaw = rawText;

                            ParsedSegments segs = parseCaptionSegments(rawText);
                            CharSequence rendered = renderCaption(rawText, segs, state);
                            if (rendered != null) {
                                state.lastRendered = rendered;
                                param.args[0] = rendered;
                            }

                            if (needsTranslation(segs)) {
                                long delayMs = computeSmartDelayMs(segs, state, false);
                                scheduleTranslate(tv, state, delayMs);
                            } else {
                                cancelPending(state);
                            }
                        }
                    });
        } catch (Throwable t) {
            XposedBridge.log(TAG + "Failed to hook TextView.setText: " + t);
        }
    }

    private static void hookCaptionHideGrace() {
        try {
            XposedHelpers.findAndHookMethod(View.class, "animate", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (!(param.thisObject instanceof View)) {
                        return;
                    }
                    View v = (View) param.thisObject;
                    boolean isCaptionRoot;
                    synchronized (STATES) {
                        isCaptionRoot = CAPTION_ROOTS.containsKey(v);
                    }
                    if (!isCaptionRoot) {
                        return;
                    }
                    Object res = param.getResult();
                    if (res instanceof ViewPropertyAnimator) {
                        ViewPropertyAnimator vpa = (ViewPropertyAnimator) res;
                        synchronized (STATES) {
                            ANIMATOR_TO_ROOT.put(vpa, new WeakReference<>(v));
                        }
                        // Reset any leftover startDelay from a previous hide fade.
                        vpa.setStartDelay(0L);
                    }
                }
            });

            XposedHelpers.findAndHookMethod(
                    ViewPropertyAnimator.class,
                    "alpha",
                    float.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            ViewPropertyAnimator vpa = (ViewPropertyAnimator) param.thisObject;
                            View root = null;
                            TextView tv = null;
                            synchronized (STATES) {
                                WeakReference<View> rootRef = ANIMATOR_TO_ROOT.get(vpa);
                                if (rootRef != null) {
                                    root = rootRef.get();
                                }
                                if (root != null) {
                                    WeakReference<TextView> tvRef = CAPTION_ROOTS.get(root);
                                    if (tvRef != null) {
                                        tv = tvRef.get();
                                    }
                                }
                            }
                            if (root == null) {
                                return;
                            }
                            float targetAlpha = ((Float) param.args[0]).floatValue();
                            long holdMs = cfgHideDelayMs;
                            if (targetAlpha <= 0.01f && cfgEnabled && holdMs > 0L) {
                                vpa.setStartDelay(holdMs);
                                if (tv != null) {
                                    CaptionState state;
                                    synchronized (STATES) {
                                        state = STATES.get(tv);
                                    }
                                    if (state != null) {
                                        state.hideGraceUntilMs = System.currentTimeMillis() + holdMs;
                                        flushPendingTranslation(tv, state);
                                    }
                                }
                                long nowLog = System.currentTimeMillis();
                                if (nowLog - lastHoldLogMs >= 5000L) {
                                    lastHoldLogMs = nowLog;
                                    XposedBridge.log(TAG + "Holding caption overlay for " + holdMs + "ms on pause");
                                }
                            } else if (targetAlpha > 0.01f) {
                                vpa.setStartDelay(0L);
                                if (tv != null) {
                                    synchronized (STATES) {
                                        CaptionState state = STATES.get(tv);
                                        if (state != null) {
                                            state.hideGraceUntilMs = 0L;
                                        }
                                    }
                                }
                            }
                        }
                    });
            XposedBridge.log(TAG + "Hooked caption hide grace (View.animate + ViewPropertyAnimator.alpha)");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hookCaptionHideGrace skipped: " + t);
        }
    }

    private static void hookCaptionsSettingsActivity(ClassLoader classLoader) {
        try {
            Class<?> actCls = XposedHelpers.findClassIfExists(SETTINGS_ACT, classLoader);
            if (actCls == null) {
                XposedBridge.log(TAG + "CaptionsSettingsActivity not found, skipping settings button hook");
                return;
            }
            XposedHelpers.findAndHookMethod(actCls, "onResume", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (!(param.thisObject instanceof Activity)) {
                        return;
                    }
                    final Activity act = (Activity) param.thisObject;
                    worker().execute(() -> {
                        fetchConfigSync(act.getApplicationContext());
                        postMain(() -> injectSettingsButton(act));
                    });
                }
            });
            XposedBridge.log(TAG + "Hooked CaptionsSettingsActivity.onResume");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "CaptionsSettingsActivity hook skipped: " + t);
        }
    }

    private static boolean isCaptionsTextView(TextView tv) {
        int id = tv.getId();
        if (id == View.NO_ID) {
            return false;
        }
        if (idsResolved) {
            return id == captionsTextId;
        }
        try {
            Resources res = tv.getResources();
            String entry = res.getResourceEntryName(id);
            if ("captions_text".equals(entry)) {
                captionsTextId = id;
                String pkg = res.getResourcePackageName(id);
                captionsMainContainerId = res.getIdentifier("captions_box_main_container", "id", pkg);
                captionsBoxId = res.getIdentifier("captions_box", "id", pkg);
                captionsScrollId = res.getIdentifier("captions_scroll_view", "id", pkg);
                idsResolved = true;
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static ViewGroup findOverlayContainer(TextView captionsTv) {
        ViewGroup box = findAncestorById(captionsTv, captionsMainContainerId, "captions_box_main_container");
        if (box instanceof RelativeLayout || box instanceof FrameLayout) {
            return box;
        }
        box = findAncestorById(captionsTv, captionsBoxId, "captions_box");
        if (box instanceof RelativeLayout || box instanceof FrameLayout) {
            return box;
        }
        ViewParent p = captionsTv.getParent();
        while (p instanceof View) {
            if (p instanceof RelativeLayout || p instanceof FrameLayout) {
                return (ViewGroup) p;
            }
            p = p.getParent();
        }
        return null;
    }

    private static void ensureOverlayChip(final TextView captionsTv) {
        try {
            ViewGroup box = findOverlayContainer(captionsTv);
            if (box == null) {
                return;
            }
            final Context appCtx = captionsTv.getContext().getApplicationContext();
            View existing = box.findViewWithTag(CHIP_TAG);
            if (!cfgShowChip) {
                if (existing != null) {
                    existing.setVisibility(View.GONE);
                }
                return;
            }
            if (existing instanceof TextView) {
                existing.setVisibility(View.VISIBLE);
                styleChip((TextView) existing);
                existing.bringToFront();
                return;
            }

            final TextView chip = new TextView(captionsTv.getContext());
            chip.setTag(CHIP_TAG);
            chip.setClickable(true);
            chip.setFocusable(false);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            chip.setTypeface(Typeface.DEFAULT_BOLD);
            int padH = dp(captionsTv.getContext(), 9);
            int padV = dp(captionsTv.getContext(), 3);
            chip.setPadding(padH, padV, padH, padV);
            chip.setElevation(dp(captionsTv.getContext(), 8));
            styleChip(chip);

            ViewGroup.LayoutParams lp;
            if (box instanceof RelativeLayout) {
                RelativeLayout.LayoutParams rlp = new RelativeLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.addRule(RelativeLayout.ALIGN_PARENT_TOP);
                rlp.addRule(RelativeLayout.ALIGN_PARENT_END);
                rlp.topMargin = dp(captionsTv.getContext(), 2);
                rlp.setMarginEnd(dp(captionsTv.getContext(), 2));
                lp = rlp;
            } else {
                FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP | Gravity.END);
                flp.topMargin = dp(captionsTv.getContext(), 3);
                flp.setMarginEnd(dp(captionsTv.getContext(), 4));
                lp = flp;
            }

            chip.setOnClickListener(v -> worker().execute(() -> {
                Bundle res = callBridge(appCtx, TranslateBridgeProvider.METHOD_TOGGLE_ENABLED, null);
                if (res != null) {
                    applyConfigBundle(res);
                } else {
                    cfgEnabled = !cfgEnabled;
                }
                postMain(() -> {
                    styleChip(chip);
                    reapplyLatestCaption(captionsTv);
                });
            }));

            chip.setOnLongClickListener(v -> {
                openModuleSettings(v.getContext());
                return true;
            });

            box.addView(chip, lp);
            chip.bringToFront();
            XposedBridge.log(TAG + "Overlay chip attached to " + box.getClass().getSimpleName());
        } catch (Throwable t) {
            XposedBridge.log(TAG + "ensureOverlayChip error: " + t);
        }
    }

    private static boolean isTurkishUi() {
        if (PrefsStore.APP_LANG_TR.equals(cfgAppLang)) {
            return true;
        }
        if (PrefsStore.APP_LANG_EN.equals(cfgAppLang)) {
            return false;
        }
        return "tr".equalsIgnoreCase(Locale.getDefault().getLanguage());
    }

    private static void styleChip(TextView chip) {
        String tgtUpper = cfgTargetLang == null ? "TR" : cfgTargetLang.toUpperCase(Locale.ROOT);
        if (isTurkishUi()) {
            chip.setText(cfgEnabled ? ("\u00c7evir: " + tgtUpper) : "\u00c7evir: Kapal\u0131");
        } else {
            chip.setText(cfgEnabled ? ("Translate: " + tgtUpper) : "Translate: Off");
        }
        chip.setTextColor(Color.WHITE);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(chip.getContext(), 12));
        bg.setColor(cfgEnabled ? 0xCC1C7ED6 : 0xAA374151);
        bg.setStroke(dp(chip.getContext(), 1), cfgEnabled ? 0x8093C5FD : 0x559CA3AF);
        chip.setBackground(bg);
    }

    private static void reapplyLatestCaption(TextView tv) {
        CaptionState state;
        synchronized (STATES) {
            state = STATES.get(tv);
        }
        if (state == null) {
            return;
        }
        String raw = state.lastRaw;
        if (raw == null) {
            return;
        }
        if (!cfgEnabled) {
            cancelPending(state);
            state.lastRendered = null;
            setCaptionTextDirect(tv, raw);
            return;
        }
        if (raw.trim().isEmpty()) {
            return;
        }
        ParsedSegments segs = parseCaptionSegments(raw);
        CharSequence rendered = renderCaption(raw, segs, state);
        if (rendered != null) {
            state.lastRendered = rendered;
            setCaptionTextDirect(tv, rendered);
        }
        if (needsTranslation(segs)) {
            state.forceImmediate = true;
            scheduleTranslate(tv, state, 0L);
        }
    }

    private static void injectSettingsButton(final Activity act) {
        try {
            ViewGroup content = act.findViewById(android.R.id.content);
            if (content == null) {
                return;
            }
            TextView btn;
            View existing = content.findViewWithTag(SETTINGS_BTN_TAG);
            if (existing instanceof TextView) {
                btn = (TextView) existing;
            } else {
                btn = new TextView(act);
                btn.setTag(SETTINGS_BTN_TAG);
                btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                btn.setTypeface(Typeface.DEFAULT_BOLD);
                btn.setTextColor(Color.WHITE);
                int padH = dp(act, 16);
                int padV = dp(act, 11);
                btn.setPadding(padH, padV, padH, padV);
                btn.setElevation(dp(act, 6));

                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                final int baseBottom = dp(act, 20);
                lp.bottomMargin = baseBottom;

                btn.setOnApplyWindowInsetsListener((v, insets) -> {
                    int navBottom = 0;
                    try {
                        navBottom = insets.getSystemWindowInsetBottom();
                    } catch (Throwable ignored) {
                    }
                    ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
                    mlp.bottomMargin = baseBottom + navBottom;
                    v.setLayoutParams(mlp);
                    return insets;
                });

                btn.setOnClickListener(v -> openModuleSettings(act));
                content.addView(btn, lp);
                btn.requestApplyInsets();
            }

            String tgtUpper = cfgTargetLang == null ? "TR" : cfgTargetLang.toUpperCase(Locale.ROOT);
            if (isTurkishUi()) {
                String stateStr = cfgEnabled ? ("A\u00e7\u0131k (" + tgtUpper + ")") : "Kapal\u0131";
                btn.setText("\ud83c\udf10 Canl\u0131 Altyaz\u0131 \u00c7evirisi: " + stateStr);
            } else {
                String stateStr = cfgEnabled ? ("On (" + tgtUpper + ")") : "Off";
                btn.setText("\ud83c\udf10 Live Caption Translate: " + stateStr);
            }
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(act, 22));
            bg.setColor(cfgEnabled ? 0xEE1C7ED6 : 0xEE4B5563);
            bg.setStroke(dp(act, 1), 0x80FFFFFF);
            btn.setBackground(bg);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "injectSettingsButton error: " + t);
        }
    }

    private static void openModuleSettings(Context ctx) {
        try {
            Intent intent = new Intent();
            intent.setClassName(MODULE_PKG, MODULE_PKG + ".MainActivity");
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "Failed to launch MainActivity: " + t);
        }
    }

    private static void maybeRefreshConfigAsync(final Context ctx, final TextView tv) {
        long now = System.currentTimeMillis();
        if (now - lastConfigFetchMs < 2000L) {
            return;
        }
        lastConfigFetchMs = now;
        final Context appCtx = ctx.getApplicationContext();
        final WeakReference<TextView> tvRef = new WeakReference<>(tv);
        worker().execute(() -> {
            boolean changed = fetchConfigSync(appCtx);
            if (changed) {
                postMain(() -> {
                    TextView view = tvRef.get();
                    if (view != null) {
                        ensureOverlayChip(view);
                        reapplyLatestCaption(view);
                    }
                });
            }
        });
    }

    private static void logErrRateLimited(String msg) {
        long now = System.currentTimeMillis();
        if (now - lastErrLogMs >= 5000L) {
            lastErrLogMs = now;
            XposedBridge.log(TAG + msg);
        }
    }

    private static Bundle callBridge(Context appCtx, String op, Bundle extras) {
        // Tier 1: Direct IPC (works on all Android ROMs when System Framework [android] hook is active or unrestricted)
        if (!directBlocked) {
            try {
                Bundle direct = appCtx.getContentResolver().call(TranslateBridgeProvider.CONTENT_URI, op, null, extras);
                if (direct != null) {
                    return direct;
                }
            } catch (SecurityException se) {
                String msg = se.getMessage();
                if (msg != null && msg.contains("association not allowed")) {
                    directBlocked = true;
                    XposedBridge.log(TAG + "Direct IPC blocked by <allow-association>; falling back to SystemUI relay");
                } else {
                    logErrRateLimited("Direct IPC SecurityException (" + op + "): " + se);
                }
            } catch (Throwable t) {
                logErrRateLimited("Direct IPC error (" + op + "): " + t);
            }
        }

        if (relayUnavailable) {
            if (directBlocked) {
                logErrRateLimited("Direct IPC blocked by <allow-association> and Samsung SystemUI relay is unavailable on this ROM; enable System Framework [android] in LSPosed/Vector scope and reboot");
            }
            return null;
        }

        // Tier 2: Samsung One UI zero-reboot fallback via SystemUI PluginLockProvider relay
        try {
            Bundle res = appCtx.getContentResolver().call(RELAY_URI, RELAY_METHOD, op, extras);
            if (res == null || !res.getBoolean(EXTRA_RELAYED, false)) {
                logErrRateLimited("IPC bridge inactive for op=" + op
                        + " (enable System Framework [android] + reboot, or on Samsung enable SystemUI in LSPosed scope)");
                return null;
            }
            return res;
        } catch (Throwable t) {
            if (t instanceof IllegalArgumentException
                    && t.getMessage() != null
                    && t.getMessage().contains("Unknown authority")) {
                relayUnavailable = true;
                logErrRateLimited("Direct IPC failed and Samsung SystemUI relay is unavailable on this ROM (enable System Framework [android] in LSPosed/Vector scope and reboot): " + t);
            } else {
                logErrRateLimited("callBridge error (" + op + "): " + t);
            }
            return null;
        }
    }

    private static boolean fetchConfigSync(Context appCtx) {
        Bundle b = callBridge(appCtx, TranslateBridgeProvider.METHOD_GET_CONFIG, null);
        if (b == null) {
            return false;
        }
        configLoadedOnce = true;
        return applyConfigBundle(b);
    }

    private static boolean applyConfigBundle(Bundle b) {
        if (b == null || !b.containsKey(PrefsStore.KEY_TARGET_LANG)) {
            return false;
        }
        boolean e = b.getBoolean(PrefsStore.KEY_ENABLED, cfgEnabled);
        String appLang = b.getString(PrefsStore.KEY_APP_LANG, cfgAppLang);
        String s = b.getString(PrefsStore.KEY_SOURCE_LANG, cfgSourceLang);
        String t = b.getString(PrefsStore.KEY_TARGET_LANG, cfgTargetLang);
        String eng = b.getString(PrefsStore.KEY_ENGINE, cfgEngine);
        String mode = b.getString(PrefsStore.KEY_DISPLAY_MODE, cfgDisplayMode);
        boolean chip = b.getBoolean(PrefsStore.KEY_SHOW_OVERLAY_CHIP, cfgShowChip);
        int hideSec = b.getInt(PrefsStore.KEY_HIDE_DELAY_SEC, (int) (cfgHideDelayMs / 1000L));
        long hideMs = Math.max(0, Math.min(15, hideSec)) * 1000L;

        boolean langOrEngineChanged = !TextUtils.equals(s, cfgSourceLang)
                || !TextUtils.equals(t, cfgTargetLang)
                || !TextUtils.equals(eng, cfgEngine);
        boolean modeChanged = !TextUtils.equals(mode, cfgDisplayMode);
        boolean appLangChanged = !TextUtils.equals(appLang, cfgAppLang);
        boolean changed = (e != cfgEnabled) || langOrEngineChanged
                || modeChanged || appLangChanged || (chip != cfgShowChip) || (hideMs != cfgHideDelayMs);

        cfgEnabled = e;
        cfgAppLang = appLang;
        cfgSourceLang = s;
        cfgTargetLang = t;
        cfgEngine = eng;
        cfgDisplayMode = mode;
        cfgShowChip = chip;
        cfgHideDelayMs = hideMs;

        if (langOrEngineChanged || modeChanged) {
            if (langOrEngineChanged) {
                LOCAL_CACHE.clear();
            }
            synchronized (STATES) {
                for (CaptionState st : STATES.values()) {
                    if (st != null) {
                        st.lastTranslatedActiveRaw = "";
                        st.lastTranslatedActiveText = "";
                        st.lastRendered = null;
                    }
                }
            }
        }
        if (changed || !configLoadedOnce) {
            XposedBridge.log(TAG + "Config updated: enabled=" + cfgEnabled
                    + " src=" + cfgSourceLang + " tgt=" + cfgTargetLang
                    + " engine=" + cfgEngine + " mode=" + cfgDisplayMode
                    + " hideDelay=" + (cfgHideDelayMs / 1000L) + "s");
        }
        return changed;
    }

    private static void cancelPending(CaptionState state) {
        if (state.pendingDebounce != null) {
            state.pendingDebounce.cancel(false);
            state.pendingDebounce = null;
        }
    }

    private static void flushPendingTranslation(TextView tv, CaptionState state) {
        if (!cfgEnabled || TextUtils.isEmpty(state.lastRaw)) {
            return;
        }
        ParsedSegments segs = parseCaptionSegments(state.lastRaw);
        if (!needsTranslation(segs)) {
            return;
        }
        state.forceImmediate = true;
        scheduleTranslate(tv, state, 0L);
    }

    private static void scheduleTranslate(final TextView tv, final CaptionState state, long delayMs) {
        state.dirty = true;
        if (state.inFlight.get()) {
            // Single-flight: current worker will pick up dirty=true after finishing
            return;
        }
        cancelPending(state);
        final WeakReference<TextView> tvRef = new WeakReference<>(tv);
        final Context appCtx = tv.getContext().getApplicationContext();

        state.pendingDebounce = worker().schedule(() -> {
            runTranslateCycle(tvRef, appCtx, state);
        }, Math.max(0L, delayMs), TimeUnit.MILLISECONDS);
    }

    private static void runTranslateCycle(
            final WeakReference<TextView> tvRef,
            final Context appCtx,
            final CaptionState state) {
        if (!state.inFlight.compareAndSet(false, true)) {
            state.dirty = true;
            return;
        }
        try {
            if (!configLoadedOnce) {
                fetchConfigSync(appCtx);
            }
            if (!cfgEnabled) {
                return;
            }

            final String snapshotRaw = state.lastRaw;
            state.dirty = false;
            state.forceImmediate = false;
            if (TextUtils.isEmpty(snapshotRaw) || snapshotRaw.trim().isEmpty()) {
                return;
            }

            final String reqTarget = cfgTargetLang;
            final String reqSource = cfgSourceLang;
            final String reqEngine = cfgEngine;
            state.lastTranslateStartMs = System.currentTimeMillis();

            ParsedSegments segs = parseCaptionSegments(snapshotRaw);

            // 1. Translate up to last 3 uncached completed sentences
            List<String> uncachedCompleted = new ArrayList<>();
            for (Segment seg : segs.segments) {
                if (seg.completed && seg.translatable && !LOCAL_CACHE.containsKey(cacheKey(seg.text))) {
                    if (!uncachedCompleted.contains(seg.text)) {
                        uncachedCompleted.add(seg.text);
                    }
                }
            }
            if (uncachedCompleted.size() > 3) {
                uncachedCompleted = uncachedCompleted.subList(uncachedCompleted.size() - 3, uncachedCompleted.size());
            }
            if (!uncachedCompleted.isEmpty()) {
                translateCompletedBatch(appCtx, state, uncachedCompleted, reqSource, reqTarget, reqEngine);
            }

            // 2. Translate active trailing clause as ONE coherent block (no mixed-language stitching)
            Segment active = segs.activeSegment;
            if (active != null && active.translatable && cfgEnabled && TextUtils.equals(reqTarget, cfgTargetLang)) {
                String activeKey = cacheKey(active.text);
                String cachedActive = LOCAL_CACHE.get(activeKey);
                if (cachedActive != null) {
                    state.lastTranslatedActiveRaw = active.text;
                    state.lastTranslatedActiveText = cachedActive;
                } else if (countWords(active.text) >= 2 || endsWithPunctuation(active.text) || segs.segments.size() == 1) {
                    Bundle res = callTranslateSingle(appCtx, active.text, reqSource, reqTarget, reqEngine);
                    if (res != null && res.getBoolean(TranslateBridgeProvider.EXTRA_OK, false)) {
                        String tr = res.getString(TranslateBridgeProvider.EXTRA_TRANSLATED);
                        if (!TextUtils.isEmpty(tr) && TextUtils.equals(reqTarget, cfgTargetLang)) {
                            LOCAL_CACHE.put(activeKey, tr);
                            state.lastTranslatedActiveRaw = active.text;
                            state.lastTranslatedActiveText = tr;
                            logTxRateLimited(reqSource, reqTarget, res);
                        }
                    } else if (res != null) {
                        logErrRateLimited("Translate failed: " + res.getString(TranslateBridgeProvider.EXTRA_ERROR));
                    }
                }
            }

            if (!cfgEnabled) {
                return;
            }
            String currentRaw = state.lastRaw;
            if (TextUtils.isEmpty(currentRaw) || currentRaw.trim().isEmpty()) {
                return;
            }
            ParsedSegments latestSegs = parseCaptionSegments(currentRaw);
            final CharSequence rendered = renderCaption(currentRaw, latestSegs, state);
            if (rendered != null) {
                state.lastRendered = rendered;
                postMain(() -> {
                    TextView view = tvRef.get();
                    if (view == null || !view.isAttachedToWindow() || !cfgEnabled) {
                        return;
                    }
                    setCaptionTextDirect(view, rendered);
                    ensureOverlayChip(view);
                });
            }
        } catch (Throwable t) {
            logErrRateLimited("runTranslateCycle error: " + t);
        } finally {
            state.inFlight.set(false);
            if (state.dirty && cfgEnabled) {
                TextView view = tvRef.get();
                if (view != null && !TextUtils.isEmpty(state.lastRaw)) {
                    ParsedSegments nextSegs = parseCaptionSegments(state.lastRaw);
                    if (needsTranslation(nextSegs)) {
                        long nextDelay = computeSmartDelayMs(nextSegs, state, state.forceImmediate);
                        scheduleTranslate(view, state, nextDelay);
                    }
                }
            }
        }
    }

    private static void translateCompletedBatch(
            Context appCtx,
            CaptionState state,
            List<String> sentences,
            String reqSource,
            String reqTarget,
            String reqEngine) {
        if (sentences.size() > 1) {
            StringBuilder joined = new StringBuilder();
            for (int i = 0; i < sentences.size(); i++) {
                if (i > 0) {
                    joined.append('\n');
                }
                joined.append(sentences.get(i));
            }
            Bundle batchRes = callTranslateSingle(appCtx, joined.toString(), reqSource, reqTarget, reqEngine);
            if (batchRes != null && batchRes.getBoolean(TranslateBridgeProvider.EXTRA_OK, false)) {
                String trAll = batchRes.getString(TranslateBridgeProvider.EXTRA_TRANSLATED);
                if (!TextUtils.isEmpty(trAll) && TextUtils.equals(reqTarget, cfgTargetLang)) {
                    String[] parts = trAll.split("\n", -1);
                    if (parts.length == sentences.size()) {
                        boolean allNonEmpty = true;
                        for (String p : parts) {
                            if (p.trim().isEmpty()) {
                                allNonEmpty = false;
                                break;
                            }
                        }
                        if (allNonEmpty) {
                            for (int i = 0; i < sentences.size(); i++) {
                                LOCAL_CACHE.put(cacheKey(sentences.get(i)), parts[i].trim());
                            }
                            logTxRateLimited(reqSource, reqTarget, batchRes);
                            return;
                        }
                    }
                }
            }
        }

        for (String sentence : sentences) {
            if (!cfgEnabled || !TextUtils.equals(reqTarget, cfgTargetLang)) {
                return;
            }
            String key = cacheKey(sentence);
            if (LOCAL_CACHE.containsKey(key)) {
                continue;
            }
            Bundle res = callTranslateSingle(appCtx, sentence, reqSource, reqTarget, reqEngine);
            if (res != null && res.getBoolean(TranslateBridgeProvider.EXTRA_OK, false)) {
                String tr = res.getString(TranslateBridgeProvider.EXTRA_TRANSLATED);
                if (!TextUtils.isEmpty(tr) && TextUtils.equals(reqTarget, cfgTargetLang)) {
                    LOCAL_CACHE.put(key, tr);
                    logTxRateLimited(reqSource, reqTarget, res);
                }
            } else if (res != null) {
                logErrRateLimited("Translate failed: " + res.getString(TranslateBridgeProvider.EXTRA_ERROR));
            }
        }
    }

    private static ResultReceiver toIpcReceiver(ResultReceiver local) {
        // Re-parcel through bootclasspath ResultReceiver so SystemUI relay avoids ClassNotFoundException.
        Parcel parcel = Parcel.obtain();
        try {
            local.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            return ResultReceiver.CREATOR.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }
    }

    private static Bundle callTranslateSingle(
            Context appCtx, String text, String reqSource, String reqTarget, String reqEngine) {
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<Bundle> resultRef = new AtomicReference<>();
        final ResultReceiver localReceiver = new ResultReceiver(null) {
            @Override
            protected void onReceiveResult(int resultCode, Bundle resultData) {
                resultRef.set(resultData);
                latch.countDown();
            }
        };

        Bundle extras = new Bundle();
        extras.putString(TranslateBridgeProvider.EXTRA_TEXT, text);
        extras.putString(PrefsStore.KEY_SOURCE_LANG, reqSource);
        extras.putString(PrefsStore.KEY_TARGET_LANG, reqTarget);
        extras.putString(PrefsStore.KEY_ENGINE, reqEngine);
        extras.putParcelable(TranslateBridgeProvider.EXTRA_RESULT_RECEIVER, toIpcReceiver(localReceiver));

        Bundle ack = callBridge(appCtx, TranslateBridgeProvider.METHOD_TRANSLATE, extras);
        if (ack == null || !ack.getBoolean(TranslateBridgeProvider.EXTRA_ASYNC, false)) {
            return ack;
        }

        try {
            if (!latch.await(8000L, TimeUnit.MILLISECONDS)) {
                Bundle err = new Bundle();
                err.putBoolean(TranslateBridgeProvider.EXTRA_OK, false);
                err.putString(TranslateBridgeProvider.EXTRA_ERROR, "Translation timed out");
                return err;
            }
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            Bundle err = new Bundle();
            err.putBoolean(TranslateBridgeProvider.EXTRA_OK, false);
            err.putString(TranslateBridgeProvider.EXTRA_ERROR, "Translation interrupted");
            return err;
        }

        Bundle result = resultRef.get();
        if (result == null) {
            Bundle err = new Bundle();
            err.putBoolean(TranslateBridgeProvider.EXTRA_OK, false);
            err.putString(TranslateBridgeProvider.EXTRA_ERROR, "Empty async translation result");
            return err;
        }
        return result;
    }

    private static void logTxRateLimited(String reqSource, String reqTarget, Bundle res) {
        long nowLog = System.currentTimeMillis();
        if (nowLog - lastTxLogMs >= 8000L) {
            lastTxLogMs = nowLog;
            XposedBridge.log(TAG + "Translated [" + reqSource + "->" + reqTarget + "] ("
                    + res.getString(TranslateBridgeProvider.EXTRA_ENGINE_USED) + ", "
                    + res.getLong(TranslateBridgeProvider.EXTRA_LATENCY_MS) + "ms)");
        }
    }

    private static ScheduledExecutorService worker() {
        ScheduledExecutorService w = workerExec;
        if (w == null) {
            synchronized (HookEntry.class) {
                w = workerExec;
                if (w == null) {
                    w = Executors.newScheduledThreadPool(2);
                    workerExec = w;
                }
            }
        }
        return w;
    }

    private static void postMain(Runnable r) {
        Handler h = mainHandler;
        if (h == null) {
            Looper looper = Looper.getMainLooper();
            if (looper == null) {
                return;
            }
            h = new Handler(looper);
            mainHandler = h;
        }
        h.post(r);
    }

    private static void setCaptionTextDirect(final TextView tv, CharSequence text) {
        IN_HOOK.set(Boolean.TRUE);
        try {
            tv.setText(text, TextView.BufferType.SPANNABLE);
        } finally {
            IN_HOOK.set(Boolean.FALSE);
        }
        tv.post(() -> {
            ViewGroup sv = findAncestorById(tv, captionsScrollId, "captions_scroll_view");
            if (sv instanceof ScrollView) {
                ((ScrollView) sv).fullScroll(View.FOCUS_DOWN);
            }
        });
    }

    private static final class Segment {
        final String text;
        final boolean lineBreakBefore;
        final boolean completed;
        final boolean translatable;

        Segment(String text, boolean lineBreakBefore, boolean completed, boolean translatable) {
            this.text = text;
            this.lineBreakBefore = lineBreakBefore;
            this.completed = completed;
            this.translatable = translatable;
        }
    }

    private static final class ParsedSegments {
        final List<Segment> segments;
        final Segment activeSegment;

        ParsedSegments(List<Segment> segments, Segment activeSegment) {
            this.segments = segments;
            this.activeSegment = activeSegment;
        }
    }

    private static ParsedSegments parseCaptionSegments(String rawText) {
        List<Segment> all = new ArrayList<>();
        if (rawText == null || rawText.trim().isEmpty()) {
            return new ParsedSegments(all, null);
        }
        String[] lines = rawText.split("\n", -1);
        for (int lineIdx = 0; lineIdx < lines.length; lineIdx++) {
            List<String> pieces = splitLineToChunks(lines[lineIdx]);
            for (int pieceIdx = 0; pieceIdx < pieces.size(); pieceIdx++) {
                String trimmed = pieces.get(pieceIdx).trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                boolean isSound = SOUND_LABEL.matcher(trimmed).matches();
                boolean lineBreak = (pieceIdx == 0 && !all.isEmpty());
                boolean isLastOverall = (lineIdx == lines.length - 1) && (pieceIdx == pieces.size() - 1);
                boolean completed = !isLastOverall || endsWithPunctuation(trimmed) || isSound;
                all.add(new Segment(trimmed, lineBreak, completed, !isSound));
            }
        }

        if (all.size() > MAX_SEGMENTS_WINDOW) {
            List<Segment> trimmed = new ArrayList<>(all.subList(all.size() - MAX_SEGMENTS_WINDOW, all.size()));
            Segment first = trimmed.get(0);
            if (first.lineBreakBefore) {
                trimmed.set(0, new Segment(first.text, false, first.completed, first.translatable));
            }
            all = trimmed;
        }

        Segment active = null;
        if (!all.isEmpty()) {
            Segment last = all.get(all.size() - 1);
            if (!last.completed && last.translatable) {
                active = last;
            }
        }
        return new ParsedSegments(all, active);
    }

    private static boolean needsTranslation(ParsedSegments segs) {
        for (Segment seg : segs.segments) {
            if (seg.translatable && !LOCAL_CACHE.containsKey(cacheKey(seg.text))) {
                return true;
            }
        }
        return false;
    }

    private static long computeSmartDelayMs(ParsedSegments segs, CaptionState state, boolean immediate) {
        if (immediate) {
            return 0L;
        }
        for (Segment seg : segs.segments) {
            if (seg.completed && seg.translatable && !LOCAL_CACHE.containsKey(cacheKey(seg.text))) {
                return 80L;
            }
        }
        Segment active = segs.activeSegment;
        if (active == null) {
            return 0L;
        }
        if (endsWithPunctuation(active.text)) {
            return 80L;
        }
        int words = countWords(active.text);
        if (words < 2 && segs.segments.size() == 1) {
            return 600L;
        }
        int wordDelta = Math.abs(words - countWords(state.lastTranslatedActiveRaw));
        int charDelta = Math.abs(active.text.length() - state.lastTranslatedActiveRaw.length());
        long elapsed = System.currentTimeMillis() - state.lastTranslateStartMs;

        if (!sameClausePrefix(active.text, state.lastTranslatedActiveRaw) && words >= 3) {
            return 280L;
        }
        if (wordDelta >= 6 || charDelta >= 36) {
            return elapsed >= 850L ? 120L : Math.max(150L, 850L - elapsed);
        }
        // Wait for speaker pause or larger phrase growth instead of chopping word-by-word
        return 550L;
    }

    private static CharSequence renderCaption(String rawText, ParsedSegments segs, CaptionState state) {
        if (segs.segments.isEmpty()) {
            return null;
        }

        StringBuilder translatedOut = new StringBuilder();
        boolean hasAnyTranslation = false;

        for (Segment seg : segs.segments) {
            if (!seg.translatable) {
                appendSegText(translatedOut, seg.text, seg.lineBreakBefore);
                continue;
            }
            if (seg.completed) {
                String hit = LOCAL_CACHE.get(cacheKey(seg.text));
                if (hit != null) {
                    appendSegText(translatedOut, hit, seg.lineBreakBefore);
                    hasAnyTranslation = true;
                } else {
                    appendSegText(translatedOut, "\u2026", seg.lineBreakBefore);
                }
            } else {
                String hit = LOCAL_CACHE.get(cacheKey(seg.text));
                if (hit != null) {
                    appendSegText(translatedOut, hit, seg.lineBreakBefore);
                    hasAnyTranslation = true;
                } else if (!state.lastTranslatedActiveText.isEmpty()
                        && sameClausePrefix(seg.text, state.lastTranslatedActiveRaw)) {
                    // Show clean translated clause so far with subtle ellipsis, never mixing languages
                    appendSegText(translatedOut, state.lastTranslatedActiveText + " \u2026", seg.lineBreakBefore);
                    hasAnyTranslation = true;
                } else if (hasAnyTranslation) {
                    appendSegText(translatedOut, "\u2026", seg.lineBreakBefore);
                }
            }
        }

        if (PrefsStore.MODE_DUAL.equals(cfgDisplayMode)) {
            int windowCount = Math.min(3, segs.segments.size());
            List<Segment> origWindow = segs.segments.subList(segs.segments.size() - windowCount, segs.segments.size());
            StringBuilder origSb = new StringBuilder();
            for (int i = 0; i < origWindow.size(); i++) {
                Segment s = origWindow.get(i);
                appendSegText(origSb, s.text, i > 0 && s.lineBreakBefore);
            }
            String origStr = origSb.toString();
            String transStr = hasAnyTranslation ? translatedOut.toString() : "\u2026";
            SpannableStringBuilder ssb = new SpannableStringBuilder();
            ssb.append(origStr);
            ssb.setSpan(new ForegroundColorSpan(0xB3D1D5DB), 0, origStr.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ssb.setSpan(new RelativeSizeSpan(0.82f), 0, origStr.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ssb.append('\n');
            ssb.append(transStr);
            return ssb;
        }

        if (hasAnyTranslation) {
            return translatedOut.toString();
        }
        // Very first fragment before first translation completes: show dimmed incoming text
        SpannableStringBuilder pending = new SpannableStringBuilder(rawText);
        pending.setSpan(new ForegroundColorSpan(0xB3D1D5DB), 0, pending.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return pending;
    }

    private static void appendSegText(StringBuilder sb, String text, boolean lineBreak) {
        if (sb.length() > 0) {
            sb.append(lineBreak ? '\n' : ' ');
        }
        sb.append(text);
    }

    private static boolean endsWithPunctuation(String s) {
        if (s == null || s.isEmpty()) {
            return false;
        }
        char last = s.charAt(s.length() - 1);
        return last == '.' || last == '?' || last == '!' || last == '\u2026'
                || last == '\u3002' || last == '\uff1f' || last == '\uff01';
    }

    private static int countWords(String s) {
        if (s == null) {
            return 0;
        }
        String t = s.trim();
        if (t.isEmpty()) {
            return 0;
        }
        return t.split("\\s+").length;
    }

    private static boolean sameClausePrefix(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        String na = a.trim().toLowerCase(Locale.ROOT);
        String nb = b.trim().toLowerCase(Locale.ROOT);
        if (na.isEmpty() || nb.isEmpty()) {
            return false;
        }
        int minLen = Math.min(na.length(), nb.length());
        int checkLen = Math.min(8, minLen);
        return checkLen >= 4 && na.regionMatches(0, nb, 0, checkLen);
    }

    private static List<String> splitLineToChunks(String line) {
        List<String> out = new ArrayList<>();
        if (line == null || line.isEmpty()) {
            out.add("");
            return out;
        }
        int last = 0;
        Matcher m = SENTENCE_SPLIT.matcher(line);
        while (m.find()) {
            out.add(line.substring(last, m.start()));
            last = m.end();
        }
        if (last < line.length()) {
            out.add(line.substring(last));
        }
        return out;
    }

    private static String cacheKey(String text) {
        return cfgEngine + "|" + cfgSourceLang + "|" + cfgTargetLang + "|" + text;
    }

    private static ViewGroup findAncestorById(View v, int targetId, String expectedEntryName) {
        ViewParent p = v.getParent();
        while (p instanceof View) {
            View pv = (View) p;
            if (pv instanceof ViewGroup) {
                int id = pv.getId();
                if (targetId != 0 && id == targetId) {
                    return (ViewGroup) pv;
                }
                if (targetId == 0 && id != View.NO_ID) {
                    try {
                        if (expectedEntryName.equals(pv.getResources().getResourceEntryName(id))) {
                            return (ViewGroup) pv;
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
            p = p.getParent();
        }
        return null;
    }

    private static int dp(Context ctx, float dp) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, ctx.getResources().getDisplayMetrics()));
    }
}
