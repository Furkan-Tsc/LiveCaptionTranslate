package com.s23u.livecaption.translate;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.content.res.Resources;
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

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final String[] APP_LANG_CODES = {
            PrefsStore.APP_LANG_SYSTEM, PrefsStore.APP_LANG_EN, PrefsStore.APP_LANG_TR
    };

    private static final String[] SRC_CODES = {
            "auto", "tr", "en", "de", "fr", "es", "ja", "ko", "ru", "zh", "it", "ar", "pt"
    };

    private static final String[] TGT_CODES = {
            "tr", "en", "de", "fr", "es", "ru", "ja", "ko", "ar"
    };

    private static final String[] ENGINE_CODES = {
            PrefsStore.ENGINE_AUTO, PrefsStore.ENGINE_ONLINE, PrefsStore.ENGINE_OFFLINE
    };

    private static final String[] MODE_CODES = {
            PrefsStore.MODE_TRANSLATED_ONLY, PrefsStore.MODE_DUAL
    };

    private static final String[] HIDE_DELAY_CODES = {
            "0", "3", "5", "8", "10"
    };

    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    @Override
    protected void attachBaseContext(Context newBase) {
        try {
            String lang = PrefsStore.getAppLang(newBase);
            if (PrefsStore.APP_LANG_EN.equals(lang) || PrefsStore.APP_LANG_TR.equals(lang)) {
                Configuration config = new Configuration(newBase.getResources().getConfiguration());
                Locale locale = new Locale(lang);
                Locale.setDefault(locale);
                config.setLocale(locale);
                newBase = newBase.createConfigurationContext(config);
            }
        } catch (Throwable ignored) {
        }
        super.attachBaseContext(newBase);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Resources res = getResources();
        setTitle(getString(R.string.app_name));

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF0F172A);
        scroll.setFitsSystemWindows(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, dp(32));
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText(getString(R.string.ui_title));
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText(getString(R.string.ui_subtitle));
        sub.setTextColor(0xFF94A3B8);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        sub.setPadding(0, dp(4), 0, dp(16));
        root.addView(sub);

        LinearLayout card1 = makeCard();
        root.addView(card1);

        final Switch swEnabled = addSwitchRow(card1,
                getString(R.string.switch_enabled_title),
                getString(R.string.switch_enabled_desc),
                PrefsStore.isEnabled(this));
        swEnabled.setOnCheckedChangeListener((b, isChecked) -> PrefsStore.setEnabled(this, isChecked));

        final Switch swChip = addSwitchRow(card1,
                getString(R.string.switch_chip_title),
                getString(R.string.switch_chip_desc),
                PrefsStore.isShowOverlayChip(this));
        swChip.setOnCheckedChangeListener((b, isChecked) -> PrefsStore.setShowOverlayChip(this, isChecked));

        LinearLayout card2 = makeCard();
        root.addView(card2);

        addSpinnerRow(card2, getString(R.string.label_app_lang),
                res.getStringArray(R.array.app_lang_labels), APP_LANG_CODES,
                PrefsStore.getAppLang(this), val -> {
                    PrefsStore.setAppLang(this, val);
                    recreate();
                });

        addSpinnerRow(card2, getString(R.string.label_source_lang),
                res.getStringArray(R.array.source_lang_labels), SRC_CODES,
                PrefsStore.getSourceLang(this), val -> {
                    PrefsStore.setSourceLang(this, val);
                    TranslationEngine.clearCache();
                });

        addSpinnerRow(card2, getString(R.string.label_target_lang),
                res.getStringArray(R.array.target_lang_labels), TGT_CODES,
                PrefsStore.getTargetLang(this), val -> {
                    PrefsStore.setTargetLang(this, val);
                    TranslationEngine.clearCache();
                });

        addSpinnerRow(card2, getString(R.string.label_engine),
                res.getStringArray(R.array.engine_labels), ENGINE_CODES,
                PrefsStore.getEngine(this), val -> {
                    PrefsStore.setEngine(this, val);
                    TranslationEngine.clearCache();
                });

        addSpinnerRow(card2, getString(R.string.label_display_mode),
                res.getStringArray(R.array.display_mode_labels), MODE_CODES,
                PrefsStore.getDisplayMode(this), val -> PrefsStore.setDisplayMode(this, val));

        addSpinnerRow(card2, getString(R.string.label_hide_delay),
                res.getStringArray(R.array.hide_delay_labels), HIDE_DELAY_CODES,
                String.valueOf(PrefsStore.getHideDelaySec(this)), val -> {
                    try {
                        PrefsStore.setHideDelaySec(this, Integer.parseInt(val));
                    } catch (Throwable ignored) {
                    }
                });

        LinearLayout cardTest = makeCard();
        root.addView(cardTest);

        TextView testTitle = new TextView(this);
        testTitle.setText(getString(R.string.test_card_title));
        testTitle.setTextColor(Color.WHITE);
        testTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        testTitle.setTypeface(Typeface.DEFAULT_BOLD);
        cardTest.addView(testTitle);

        final EditText etInput = new EditText(this);
        etInput.setText(getString(R.string.test_default_input));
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
        tvOut.setText(getString(R.string.test_placeholder));
        cardTest.addView(tvOut);

        Button btnTest = makeButton(getString(R.string.test_button), 0xFF1C7ED6);
        cardTest.addView(btnTest);
        btnTest.setOnClickListener(v -> {
            final String text = etInput.getText().toString();
            if (TextUtils.isEmpty(text.trim())) {
                return;
            }
            tvOut.setText(getString(R.string.test_translating));
            final String src = PrefsStore.getSourceLang(this);
            final String tgt = PrefsStore.getTargetLang(this);
            final String eng = PrefsStore.getEngine(this);
            executor.execute(() -> {
                TranslationEngine.Result resTx = TranslationEngine.translate(getApplicationContext(), text, src, tgt, eng);
                runOnUiThread(() -> {
                    if (resTx.ok) {
                        tvOut.setTextColor(0xFF86EFAC);
                        tvOut.setText(resTx.translated + "\n(" + resTx.engineUsed + ", " + resTx.latencyMs + " ms)");
                    } else {
                        tvOut.setTextColor(0xFFFCA5A5);
                        tvOut.setText(getString(R.string.test_error_prefix) + resTx.error);
                    }
                });
            });
        });

        Button btnCaptionSettings = makeButton(getString(R.string.btn_open_caption_settings), 0xFF334155);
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
        tip.setText(getString(R.string.ui_tip));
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
