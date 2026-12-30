package com.biznes.app;

import android.Manifest;
import android.app.Activity;
import android.app.KeyguardManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {

    private static final int SAVE = 1, OPEN = 2, UNLOCK = 3, NOTIFY = 4, MIC = 5;
    private static final int MAX_FILE = 20 * 1024 * 1024;

    private WebView web;
    private String savedCallback = "onBackupSaved";
    private long stoppedAt;
    private Voice voice;
    private java.util.ArrayList<String> voiceNames;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true); // только в отладочной сборке, для тестов
        }
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true); // localStorage: здесь хранятся данные приложения
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return true; // внутри приложения открывается только своя страница
            }
        });
        voice = new Voice(this, (k, t) -> js("window.onVoice&&onVoice(" + JSONObject.quote(k) + "," + JSONObject.quote(t) + ")"));
        web.addJavascriptInterface(new Bridge(), "Android");

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#0b4537"));
        root.addView(web);

        // С Android 15 окно занимает весь экран: отступаем от системных панелей и клавиатуры
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets i = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        setContentView(root);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) { // светлые значки на зелёном фоне
            int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            getWindow().getInsetsController().setSystemBarsAppearance(0, light);
        }
        web.loadUrl("file:///android_asset/index.html");
    }

    @Override
    protected void onStop() {
        super.onStop();
        voice.cancel(); // микрофон не работает, когда приложение свёрнуто
        js("window.voiceOn&&hideSheet()");
        stoppedAt = android.os.SystemClock.elapsedRealtime();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (stoppedAt > 0) {
            voice.check(); // язык мог скачаться, пока приложение было свёрнуто
            js("window.appShow&&appShow(" + (android.os.SystemClock.elapsedRealtime() - stoppedAt) + ")");
        }
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.appBack ? window.appBack() : false", handled -> {
            if (!"true".equals(handled)) finish();
        });
    }

    private void js(String code) {
        web.evaluateJavascript(code, null);
    }

    private void start(Intent i, int code) {
        try {
            startActivityForResult(i, code);
        } catch (ActivityNotFoundException e) {
            js("toast('На телефоне нет подходящего приложения')");
        }
    }

    private File backup() {
        return new File(getCacheDir(), "backup.txt");
    }

    private void writeBackup(byte[] data) throws IOException {
        try (OutputStream o = new FileOutputStream(backup())) {
            o.write(data);
        }
    }

    private static byte[] read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        for (int n; (n = in.read(b)) > 0; ) {
            out.write(b, 0, n);
            if (out.size() > MAX_FILE) throw new IOException("too big");
        }
        return out.toByteArray();
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        Uri uri = data == null ? null : data.getData();
        if (code == UNLOCK) {
            js("onDeviceUnlock('" + (result == RESULT_OK ? "ok" : "no") + "')");
        } else if (code == SAVE && result == RESULT_OK && uri != null) {
            boolean ok = false;
            try (InputStream in = new java.io.FileInputStream(backup());
                 OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                out.write(read(in));
                ok = true;
            } catch (Exception ignored) {
            }
            js(savedCallback + "(" + ok + ")");
        } else if (code == OPEN && result == RESULT_OK && uri != null) {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                js("onBackupFile(" + JSONObject.quote(new String(read(in), StandardCharsets.UTF_8)) + ")");
            } catch (Exception e) {
                js("onBackupError()");
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (code == NOTIFY) js("onNotify(" + Reminders.allowed(this) + ")");
        if (code == MIC) {
            if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) voice.start(voiceNames);
            else js("onVoice('error','Разрешите микрофон для «Мой бизнес» в настройках телефона')");
        }
    }

    /** Функции телефона, доступные странице приложения. Вызываются не в главном потоке. */
    private class Bridge {
        @JavascriptInterface
        public void openUrl(String url) {
            Uri u = Uri.parse(url);
            boolean tel = "tel".equals(u.getScheme());
            if (!tel && !("https".equals(u.getScheme()) && "wa.me".equals(u.getHost()))) return;
            runOnUiThread(() -> start(new Intent(tel ? Intent.ACTION_DIAL : Intent.ACTION_VIEW, u)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), 0));
        }

        private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

        private void put(String name, byte[] data, String type, String callback, boolean share) {
            runOnUiThread(() -> {
                try {
                    writeBackup(data);
                } catch (IOException e) {
                    js(callback + "(false)");
                    return;
                }
                if (!share) {
                    savedCallback = callback;
                    start(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType(type).putExtra(Intent.EXTRA_TITLE, name), SAVE);
                    return;
                }
                Uri u = new Uri.Builder().scheme("content").authority(getPackageName() + ".backup").appendPath(name).build();
                Intent send = new Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, u)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                send.setClipData(android.content.ClipData.newRawUri(name, u));
                start(Intent.createChooser(send, "Куда отправить"), 0);
            });
        }

        @JavascriptInterface
        public void saveFile(String name, String text) {
            put(name, text.getBytes(StandardCharsets.UTF_8), "text/plain", "onBackupSaved", false);
        }

        @JavascriptInterface
        public void shareFile(String name, String text) {
            put(name, text.getBytes(StandardCharsets.UTF_8), "text/plain", "onBackupSaved", true);
        }

        @JavascriptInterface
        public void saveExcel(String name, String base64) {
            put(name, android.util.Base64.decode(base64, android.util.Base64.DEFAULT), XLSX, "onExcelSaved", false);
        }

        @JavascriptInterface
        public void shareExcel(String name, String base64) {
            put(name, android.util.Base64.decode(base64, android.util.Base64.DEFAULT), XLSX, "onExcelSaved", true);
        }

        @JavascriptInterface
        public void openFile() {
            runOnUiThread(() -> start(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), OPEN));
        }

        @JavascriptInterface
        public void voiceStart(String json) {
            java.util.ArrayList<String> names = new java.util.ArrayList<>();
            try {
                org.json.JSONArray a = new org.json.JSONArray(json);
                for (int i = 0; i < a.length(); i++) names.add(a.getString(i));
            } catch (org.json.JSONException ignored) {
            }
            runOnUiThread(() -> {
                voiceNames = names;
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) voice.start(names);
                else requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MIC);
            });
        }

        @JavascriptInterface
        public void voiceStop() {
            runOnUiThread(voice::stop);
        }

        @JavascriptInterface
        public void voiceCancel() {
            runOnUiThread(voice::cancel);
        }

        @JavascriptInterface
        public void voiceCheck() {
            runOnUiThread(voice::check);
        }

        @JavascriptInterface
        public void voiceDownload() {
            runOnUiThread(voice::download);
        }

        @JavascriptInterface
        public void setReminders(String json) {
            Reminders.save(getApplicationContext(), json);
        }

        @JavascriptInterface
        public boolean notifyAllowed() {
            return Reminders.allowed(MainActivity.this);
        }

        @JavascriptInterface
        public void askNotify() {
            runOnUiThread(() -> {
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIFY);
                } else {
                    js("onNotify(" + Reminders.allowed(MainActivity.this) + ")");
                }
            });
        }

        @JavascriptInterface
        public void notifySettings() {
            Intent i = Build.VERSION.SDK_INT >= 26
                    ? new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
                    : new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()));
            runOnUiThread(() -> start(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), 0));
        }

        /** С включённым PIN не показываем содержимое в списке недавних приложений. */
        @JavascriptInterface
        public void setPrivate(boolean on) {
            if (Build.VERSION.SDK_INT >= 33) runOnUiThread(() -> setRecentsScreenshotEnabled(!on));
        }

        /** «Забыли PIN»: подтверждение блокировкой самого телефона. */
        @SuppressWarnings("deprecation")
        @JavascriptInterface
        public void unlockDevice() {
            runOnUiThread(() -> {
                Intent i = getSystemService(KeyguardManager.class)
                        .createConfirmDeviceCredentialIntent("Мой бизнес", "Подтвердите, что это ваш телефон");
                if (i == null) js("onDeviceUnlock('none')");
                else start(i, UNLOCK);
            });
        }
    }
}
