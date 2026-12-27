package net.uniz.vincode;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;

public class MainActivity extends Activity {

    private static final String PREFS = "vincode_prefs";
    private static final String KEY_VIN = "vin";
    private static final String DEFAULT_VIN = "LS6C3E0Z3SB348021";

    private EditText editVin;
    private TextView textCodeCurrent;
    private TextView textCodePrev;
    private TextView textCountdown;
    private ProgressBar progressWindow;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean savingFromCode = false;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        editVin = findViewById(R.id.editVin);
        textCodeCurrent = findViewById(R.id.textCodeCurrent);
        textCodePrev = findViewById(R.id.textCodePrev);
        textCountdown = findViewById(R.id.textCountdown);
        progressWindow = findViewById(R.id.progressWindow);

        Button btnDefault = findViewById(R.id.btnDefault);
        Button btnClear = findViewById(R.id.btnClear);
        TextView textAbout = findViewById(R.id.textAbout);
        textAbout.setText(About.line(this));

        SharedPreferences prefs = getPrefs();
        String savedVin = prefs.getString(KEY_VIN, DEFAULT_VIN);
        editVin.setText(savedVin);
        editVin.setSelection(editVin.getText().length());

        editVin.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (savingFromCode) return;
                getPrefs().edit().putString(KEY_VIN, s.toString()).apply();
                refresh();
            }
        });

        btnDefault.setOnClickListener(v -> setVinText(DEFAULT_VIN));
        btnClear.setOnClickListener(v -> setVinText(""));
    }

    private void setVinText(String text) {
        savingFromCode = true;
        editVin.setText(text);
        editVin.setSelection(editVin.getText().length());
        savingFromCode = false;
        getPrefs().edit().putString(KEY_VIN, text).apply();
        refresh();
    }

    private SharedPreferences getPrefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private void refresh() {
        String vin = editVin.getText().toString().trim();
        long now = System.currentTimeMillis();

        if (vin.length() < 6) {
            textCodeCurrent.setText("------");
            textCodePrev.setText("------");
        } else {
            textCodeCurrent.setText(CodeGen.code(vin, now, false).toUpperCase(java.util.Locale.ROOT));
            textCodePrev.setText(CodeGen.code(vin, now, true).toUpperCase(java.util.Locale.ROOT));
        }

        long secondsLeft = CodeGen.secondsLeftInWindow(now);
        progressWindow.setProgress((int) secondsLeft);
        textCountdown.setText("Смена кода через: " + (secondsLeft / 60) + " мин " + (secondsLeft % 60) + " сек");
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(ticker);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(ticker);
    }
}
