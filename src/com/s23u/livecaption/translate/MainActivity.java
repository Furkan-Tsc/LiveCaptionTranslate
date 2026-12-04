package com.s23u.livecaption.translate;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final String[] SRC_CODES = {
            "auto", "tr", "en", "de", "fr", "es", "ja", "ko", "ru", "zh", "it", "ar", "pt"
    };
    private static final String[] SRC_LABELS = {
            "Otomatik Alg\u0131la (Online)", "T\u00fcrk\u00e7e (tr)", "\u0130ngilizce (en)", "Almanca (de)", "Frans\u0131zca (fr)",
            "\u0130spanyolca (es)", "Japonca (ja)", "Korece (ko)", "Rus\u00e7a (ru)",
            "\u00c7ince (zh)", "\u0130talyanca (it)", "Arap\u00e7a (ar)", "Portekizce (pt)"
    };

    private static final String[] TGT_CODES = {
            "tr", "en", "de", "fr", "es", "ru", "ja", "ko", "ar"
    };
    private static final String[] TGT_LABELS = {
            "T\u00fcrk\u00e7e (tr)", "\u0130ngilizce (en)", "Almanca (de)", "Frans\u0131zca (fr)",
            "\u0130spanyolca (es)", "Rus\u00e7a (ru)", "Japonca (ja)", "Korece (ko)", "Arap\u00e7a (ar)"
    };

    private static final String[] ENGINE_CODES = {
            PrefsStore.ENGINE_AUTO, PrefsStore.ENGINE_ONLINE, PrefsStore.ENGINE_OFFLINE
    };
    private static final String[] ENGINE_LABELS = {
            "Otomatik (Google H\u0131zl\u0131 \u00c7eviri)",
            "Sadece Online (Google)",
            "Deneysel Cihaz \u0130\u00e7i (Android Translation API)"
    };

    private static final String[] MODE_CODES = {
            PrefsStore.MODE_TRANSLATED_ONLY, PrefsStore.MODE_DUAL
    };
    private static final String[] MODE_LABELS = {
            "Sadece \u00c7eviri (Kompakt)",
            "Orijinal + \u00c7eviri (\u00c7ift Sat\u0131r)"
    };

    private static final String[] HIDE_DELAY_CODES = {
            "0", "3", "5", "8", "10"
    };
    private static final String[] HIDE_DELAY_LABELS = {
            "Kapal\u0131 (0 sn - Varsay\u0131lan)",
            "3 saniye",
            "5 saniye (\u00d6nerilen)",
            "8 saniye",
            "10 saniye"
    };

    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF0F172A);
        scroll.setFitsSystemWindows(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, dp(32));
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("Canl\u0131 Altyaz\u0131 \u00c7eviri");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Google Canl\u0131 Altyaz\u0131 (Android System Intelligence) i\u00e7in ger\u00e7ek zamanl\u0131 \u00e7eviri mod\u00fcl\u00fc");
        sub.setTextColor(0xFF94A3B8);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        sub.setPadding(0, dp(4), 0, dp(16));
        root.addView(sub);

        LinearLayout card1 = makeCard();
        root.addView(card1);

        final Switch swEnabled = addSwitchRow(card1,
                "Canl\u0131 Altyaz\u0131 \u00c7evirisi",
                "Altyaz\u0131 kutusundaki metinleri ger\u00e7ek zamanl\u0131 \u00e7evirir",
                PrefsStore.isEnabled(this));
        swEnabled.setOnCheckedChangeListener((b, isChecked) -> PrefsStore.setEnabled(this, isChecked));

        final Switch swChip = addSwitchRow(card1,
                "Altyaz\u0131 Kutusunda H\u0131zl\u0131 Buton",
                "Altyaz\u0131 kutusunun sa\u011f \u00fcst\u00fcnde a\u00e7/kapat hap\u0131 g\u00f6sterir (uzun basma ayarlar\u0131 a\u00e7ar)",
                PrefsStore.isShowOverlayChip(this));
        swChip.setOnCheckedChangeListener((b, isChecked) -> PrefsStore.setShowOverlayChip(this, isChecked));

        LinearLayout card2 = makeCard();
        root.addView(card2);

        addSpinnerRow(card2, "Kaynak Dil (Konu\u015fulan)", SRC_LABELS, SRC_CODES,
                PrefsStore.getSourceLang(this), val -> {
                    PrefsStore.setSourceLang(this, val);
                    TranslationEngine.clearCache();
                });

        addSpinnerRow(card2, "Hedef Dil (\u00c7eviri)", TGT_LABELS, TGT_CODES,
                PrefsStore.getTargetLang(this), val -> {
                    PrefsStore.setTargetLang(this, val);
                    TranslationEngine.clearCache();
                });

        addSpinnerRow(card2, "\u00c7eviri Motoru", ENGINE_LABELS, ENGINE_CODES,
                PrefsStore.getEngine(this), val -> {
                    PrefsStore.setEngine(this, val);
                    TranslationEngine.clearCache();
                });

        addSpinnerRow(card2, "Altyaz\u0131 G\u00f6r\u00fcn\u00fcm\u00fc", MODE_LABELS, MODE_CODES,
                PrefsStore.getDisplayMode(this), val -> PrefsStore.setDisplayMode(this, val));

        addSpinnerRow(card2, "Video Durdu\u011funda Bekleme S\u00fcresi", HIDE_DELAY_LABELS, HIDE_DELAY_CODES,
                String.valueOf(PrefsStore.getHideDelaySec(this)), val -> {
                    try {
                        PrefsStore.setHideDelaySec(this, Integer.parseInt(val));
                    } catch (Throwable ignored) {
                    }
                });

        LinearLayout cardTest = makeCard();
        root.addView(cardTest);

        TextView testTitle = new TextView(this);
        testTitle.setText("Canl\u0131 \u00c7eviri Testi");
        testTitle.setTextColor(Color.WHITE);
        testTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        testTitle.setTypeface(Typeface.DEFAULT_BOLD);
        cardTest.addView(testTitle);

        final EditText etInput = new EditText(this);
        etInput.setText("Hello everyone, live caption translation is working now!");
        etInput.setTextColor(Color.WHITE);
        etInput.setHintTextColor(0xFF64748B);
        etInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        etInput.setBackgroundColor(0xFF0F172A);
        int ep = dp(10);
        etInput.setPadding(ep, ep, ep, ep);
        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        etLp.topMargin = dp(8);
        cardTest.addView(etInput, etLp);

        final TextView tvOut = new TextView(this);
        tvOut.setTextColor(0xFF93C5FD);
        tvOut.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvOut.setPadding(0, dp(10), 0, dp(6));
        tvOut.setText("Test sonucu burada g\u00f6r\u00fcnecek.");
        cardTest.addView(tvOut);

        Button btnTest = makeButton("\u00c7eviriyi Test Et", 0xFF1C7ED6);
        cardTest.addView(btnTest);
        btnTest.setOnClickListener(v -> {
            final String text = etInput.getText().toString();
            if (TextUtils.isEmpty(text.trim())) {
                return;
            }
            tvOut.setText("\u00c7evriliyor...");
            final String src = PrefsStore.getSourceLang(this);
            final String tgt = PrefsStore.getTargetLang(this);
            final String eng = PrefsStore.getEngine(this);
            executor.execute(() -> {
                TranslationEngine.Result res = TranslationEngine.translate(getApplicationContext(), text, src, tgt, eng);
                runOnUiThread(() -> {
                    if (res.ok) {
                        tvOut.setTextColor(0xFF86EFAC);
                        tvOut.setText(res.translated + "\n(" + res.engineUsed + ", " + res.latencyMs + " ms)");
                    } else {
                        tvOut.setTextColor(0xFFFCA5A5);
                        tvOut.setText("Hata: " + res.error);
                    }
                });
            });
        });

        Button btnCaptionSettings = makeButton("Canl\u0131 Altyaz\u0131 Ayarlar\u0131n\u0131 A\u00e7", 0xFF334155);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = dp(8);
        root.addView(btnCaptionSettings, bLp);
        btnCaptionSettings.setOnClickListener(v -> {
            try {
                Intent i = new Intent("com.android.settings.action.live_caption_from_qs");
                startActivity(i);
            } catch (Throwable ignored) {
            }
        });

        TextView tip = new TextView(this);
        tip.setText("\u0130pucu: C\u00fcmle b\u00fct\u00fcnl\u00fc\u011f\u00fc korunarak \u00e7eviri yap\u0131l\u0131r ve video durduruldu\u011funda se\u00e7ilen bekleme s\u00fcresi boyunca altyaz\u0131 ekranda tutulur. Altyaz\u0131 kutusundaki '\u00c7evir' hap\u0131na tek dokunu\u015f \u00e7eviriyi a\u00e7\u0131p kapat\u0131r, uzun basma bu ayarlar\u0131 a\u00e7ar.");
        tip.setTextColor(0xFF94A3B8);
        tip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tip.setPadding(dp(4), dp(14), dp(4), 0);
        root.addView(tip);

        setContentView(scroll);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int p = dp(14);
        card.setPadding(p, p, p, p);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        bg.setColor(0xFF1E293B);
        card.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        card.setLayoutParams(lp);
        return card;
    }

    private Switch addSwitchRow(LinearLayout parent, String title, String desc, boolean checked) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(6), 0, dp(6));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(texts, tLp);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        texts.addView(tvTitle);

        TextView tvDesc = new TextView(this);
        tvDesc.setText(desc);
        tvDesc.setTextColor(0xFF94A3B8);
        tvDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        texts.addView(tvDesc);

        Switch sw = new Switch(this);
        sw.setChecked(checked);
        row.addView(sw);
        parent.addView(row);
        return sw;
    }

    private interface StringConsumer {
        void accept(String val);
    }

    private void addSpinnerRow(
            LinearLayout parent,
            String label,
            final String[] labels,
            final String[] codes,
            String currentCode,
            final StringConsumer onChange) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(0xFFE2E8F0);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setPadding(0, dp(8), 0, dp(4));
        parent.addView(tv);

        Spinner sp = new Spinner(this);
        GradientDrawable spBg = new GradientDrawable();
        spBg.setCornerRadius(dp(8));
        spBg.setColor(0xFF0F172A);
        sp.setBackground(spBg);
        sp.setPadding(dp(8), dp(4), dp(8), dp(4));
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, labels) {
            @Override
            public View getView(int position, View convertView, ViewGroup parentGroup) {
                View v = super.getView(position, convertView, parentGroup);
                if (v instanceof TextView) {
                    ((TextView) v).setTextColor(Color.WHITE);
                    ((TextView) v).setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                }
                return v;
            }
        };
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sp.setAdapter(adapter);
        int idx = 0;
        for (int i = 0; i < codes.length; i++) {
            if (codes[i].equals(currentCode)) {
                idx = i;
                break;
            }
        }
        sp.setSelection(idx, false);
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            boolean first = true;

            @Override
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (first) {
                    first = false;
                    return;
                }
                onChange.accept(codes[pos]);
            }

            @Override
            public void onNothingSelected(AdapterView<?> p) {
            }
        });
        parent.addView(sp);
    }

    private Button makeButton(String text, int color) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        bg.setColor(color);
        b.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        b.setLayoutParams(lp);
        return b;
    }

    private int dp(float dp) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, getResources().getDisplayMetrics()));
    }
}
