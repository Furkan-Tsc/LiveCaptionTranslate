package com.s23u.livecaption.translate;

import android.content.Context;
import android.icu.util.ULocale;
import android.text.TextUtils;
import android.view.translation.TranslationContext;
import android.view.translation.TranslationManager;
import android.view.translation.TranslationRequest;
import android.view.translation.TranslationRequestValue;
import android.view.translation.TranslationResponse;
import android.view.translation.TranslationResponseValue;
import android.view.translation.TranslationSpec;
import android.view.translation.Translator;

import org.json.JSONArray;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

public final class TranslationEngine {
    private static final int MAX_CACHE = 512;
    private static final Pattern SOUND_LABEL_PATTERN = Pattern.compile("^\\s*[\\[\\(][^\\]\\)]+[\\]\\)]\\s*$");

    private static final ExecutorService OFFLINE_CALLBACK_EXEC = Executors.newCachedThreadPool();

    private static final Map<String, String> CACHE = Collections.synchronizedMap(
            new LinkedHashMap<String, String>(MAX_CACHE, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > MAX_CACHE;
                }
            });

    private static final ConcurrentHashMap<String, Translator> TRANSLATOR_CACHE = new ConcurrentHashMap<>();
    private static final Set<String> UNSUPPORTED_OFFLINE_PAIRS = ConcurrentHashMap.newKeySet();

    private TranslationEngine() {
    }

    public static final class Result {
        public final boolean ok;
        public final String translated;
        public final String engineUsed;
        public final long latencyMs;
        public final String error;

        public Result(boolean ok, String translated, String engineUsed, long latencyMs, String error) {
            this.ok = ok;
            this.translated = translated;
            this.engineUsed = engineUsed;
            this.latencyMs = latencyMs;
            this.error = error;
        }
    }

    public static void clearCache() {
        CACHE.clear();
        UNSUPPORTED_OFFLINE_PAIRS.clear();
        for (Translator t : TRANSLATOR_CACHE.values()) {
            try {
                if (t != null && !t.isDestroyed()) {
                    t.destroy();
                }
            } catch (Throwable ignored) {
            }
        }
        TRANSLATOR_CACHE.clear();
    }

    public static Result translate(Context context, String text, String sourceLang, String targetLang, String engineMode) {
        long t0 = System.currentTimeMillis();
        if (text == null || text.trim().isEmpty()) {
            return new Result(true, text == null ? "" : text, "pass", 0, null);
        }
        if (SOUND_LABEL_PATTERN.matcher(text).matches()) {
            return new Result(true, text, "pass", 0, null);
        }

        String src = TextUtils.isEmpty(sourceLang) ? "auto" : sourceLang.trim();
        String tgt = TextUtils.isEmpty(targetLang) ? "tr" : targetLang.trim();
        String mode = TextUtils.isEmpty(engineMode) ? PrefsStore.ENGINE_AUTO : engineMode.trim();

        if (!"auto".equalsIgnoreCase(src) && normalizeTag(src).equalsIgnoreCase(normalizeTag(tgt))) {
            return new Result(true, text, "same_lang", 0, null);
        }

        String cacheKey = mode + "|" + src + "|" + tgt + "|" + text;
        String cached = CACHE.get(cacheKey);
        if (cached != null) {
            return new Result(true, cached, "cache", System.currentTimeMillis() - t0, null);
        }

        if (PrefsStore.ENGINE_OFFLINE.equals(mode)) {
            String offSrc = "auto".equalsIgnoreCase(src) ? "en" : src;
            Result off = translateOffline(context, text, offSrc, tgt);
            if (off.ok) {
                CACHE.put(cacheKey, off.translated);
            }
            return off;
        }

        if (PrefsStore.ENGINE_ONLINE.equals(mode)) {
            Result on = translateOnline(text, src, tgt);
            if (on.ok) {
                CACHE.put(cacheKey, on.translated);
            }
            return on;
        }

        // Auto routing: use fast Google Online first (covers all languages including Turkish),
        // falling back to on-device TranslationManager if network is unavailable.
        Result on = translateOnline(text, src, tgt);
        if (on.ok) {
            CACHE.put(cacheKey, on.translated);
            return on;
        }
        String offSrc = "auto".equalsIgnoreCase(src) ? "en" : src;
        Result off = translateOffline(context, text, offSrc, tgt);
        if (off.ok) {
            CACHE.put(cacheKey, off.translated);
            return off;
        }
        return on;
    }

    private static Result translateOffline(Context context, String text, String srcLang, String tgtLang) {
        long t0 = System.currentTimeMillis();
        String srcTag = normalizeTag(srcLang);
        String tgtTag = normalizeTag(tgtLang);
        String pairKey = srcTag + "->" + tgtTag;

        if (UNSUPPORTED_OFFLINE_PAIRS.contains(pairKey)) {
            return new Result(false, text, "offline", System.currentTimeMillis() - t0,
                    "Pair unsupported offline: " + pairKey);
        }

        try {
            TranslationManager tm = context.getSystemService(TranslationManager.class);
            if (tm == null) {
                return new Result(false, text, "offline", System.currentTimeMillis() - t0, "No TranslationManager");
            }

            Translator translator = TRANSLATOR_CACHE.get(pairKey);
            if (translator != null && translator.isDestroyed()) {
                TRANSLATOR_CACHE.remove(pairKey, translator);
                translator = null;
            }

            if (translator == null) {
                TranslationContext tCtx = new TranslationContext.Builder(
                        new TranslationSpec(ULocale.forLanguageTag(srcTag), TranslationSpec.DATA_FORMAT_TEXT),
                        new TranslationSpec(ULocale.forLanguageTag(tgtTag), TranslationSpec.DATA_FORMAT_TEXT))
                        .setTranslationFlags(TranslationContext.FLAG_LOW_LATENCY)
                        .build();

                CountDownLatch createLatch = new CountDownLatch(1);
                AtomicReference<Translator> ref = new AtomicReference<>();
                tm.createOnDeviceTranslator(tCtx, OFFLINE_CALLBACK_EXEC, t -> {
                    ref.set(t);
                    createLatch.countDown();
                });

                if (!createLatch.await(1500, TimeUnit.MILLISECONDS)) {
                    return new Result(false, text, "offline", System.currentTimeMillis() - t0, "Translator init timeout");
                }
                translator = ref.get();
                if (translator == null) {
                    UNSUPPORTED_OFFLINE_PAIRS.add(pairKey);
                    return new Result(false, text, "offline", System.currentTimeMillis() - t0,
                            "Offline pack unavailable: " + pairKey);
                }
                TRANSLATOR_CACHE.put(pairKey, translator);
            }

            TranslationRequest req = new TranslationRequest.Builder()
                    .setFlags(TranslationRequest.FLAG_TRANSLATION_RESULT)
                    .setTranslationRequestValues(Collections.singletonList(TranslationRequestValue.forText(text)))
                    .build();

            CountDownLatch txLatch = new CountDownLatch(1);
            AtomicReference<TranslationResponse> respRef = new AtomicReference<>();
            translator.translate(req, null, OFFLINE_CALLBACK_EXEC, resp -> {
                respRef.set(resp);
                txLatch.countDown();
            });

            if (!txLatch.await(1200, TimeUnit.MILLISECONDS)) {
                return new Result(false, text, "offline", System.currentTimeMillis() - t0, "Offline translate timeout");
            }

            TranslationResponse resp = respRef.get();
            if (resp == null || resp.getTranslationStatus() != TranslationResponse.TRANSLATION_STATUS_SUCCESS) {
                int status = resp == null ? -1 : resp.getTranslationStatus();
                if (status == TranslationResponse.TRANSLATION_STATUS_CONTEXT_UNSUPPORTED) {
                    UNSUPPORTED_OFFLINE_PAIRS.add(pairKey);
                }
                return new Result(false, text, "offline", System.currentTimeMillis() - t0,
                        "Offline status=" + status);
            }

            TranslationResponseValue val = resp.getTranslationResponseValues().get(0);
            if (val == null || val.getStatusCode() != TranslationResponseValue.STATUS_SUCCESS || val.getText() == null) {
                return new Result(false, text, "offline", System.currentTimeMillis() - t0, "Empty offline response");
            }

            String out = val.getText().toString();
            return new Result(true, out, "offline", System.currentTimeMillis() - t0, null);
        } catch (Throwable t) {
            return new Result(false, text, "offline", System.currentTimeMillis() - t0, t.toString());
        }
    }

    private static Result translateOnline(String text, String srcLang, String tgtLang) {
        long t0 = System.currentTimeMillis();
        Result last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            HttpURLConnection conn = null;
            try {
                String sl = "auto".equalsIgnoreCase(srcLang) ? "auto" : normalizeOnlineTag(srcLang);
                String tl = normalizeOnlineTag(tgtLang);
                String urlStr = "https://translate.googleapis.com/translate_a/single?client=gtx&sl="
                        + URLEncoder.encode(sl, "UTF-8")
                        + "&tl=" + URLEncoder.encode(tl, "UTF-8")
                        + "&dt=t&q=" + URLEncoder.encode(text, "UTF-8");

                conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(3000);
                conn.setReadTimeout(4000);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0");

                int code = conn.getResponseCode();
                InputStream is = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
                StringBuilder sb = new StringBuilder();
                if (is != null) {
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = br.readLine()) != null) {
                            sb.append(line);
                        }
                    }
                }
                if (code < 200 || code >= 300) {
                    conn.disconnect();
                    last = new Result(false, text, "online", System.currentTimeMillis() - t0, "HTTP " + code);
                    continue;
                }

                JSONArray root = new JSONArray(sb.toString());
                JSONArray segments = root.getJSONArray(0);
                StringBuilder out = new StringBuilder();
                for (int i = 0; i < segments.length(); i++) {
                    JSONArray seg = segments.optJSONArray(i);
                    if (seg != null && !seg.isNull(0)) {
                        out.append(seg.optString(0, ""));
                    }
                }
                String translated = out.toString();
                if (translated.isEmpty()) {
                    last = new Result(false, text, "online", System.currentTimeMillis() - t0, "Empty JSON translation");
                    continue;
                }
                return new Result(true, translated, "online", System.currentTimeMillis() - t0, null);
            } catch (Throwable t) {
                if (conn != null) {
                    conn.disconnect();
                }
                last = new Result(false, text, "online", System.currentTimeMillis() - t0, t.toString());
            }
        }
        return last != null ? last : new Result(false, text, "online", System.currentTimeMillis() - t0, "Unknown error");
    }

    private static String normalizeTag(String code) {
        if ("zh".equalsIgnoreCase(code) || "zh-CN".equalsIgnoreCase(code)) {
            return "zh";
        }
        int dash = code.indexOf('-');
        return dash > 0 ? code.substring(0, dash).toLowerCase() : code.toLowerCase();
    }

    private static String normalizeOnlineTag(String code) {
        if ("zh".equalsIgnoreCase(code)) {
            return "zh-CN";
        }
        return code;
    }
}
