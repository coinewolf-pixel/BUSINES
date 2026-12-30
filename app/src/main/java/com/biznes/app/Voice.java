package com.biznes.app;

import android.annotation.TargetApi;
import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognitionSupport;
import android.speech.RecognitionSupportCallback;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;
import java.util.List;

/** Речь в текст средствами телефона. Если русский язык скачан, работает без интернета. Только главный поток. */
class Voice implements RecognitionListener {

    interface Out {
        void send(String kind, String text);
    }

    private final Activity app;
    private final Out out;
    private SpeechRecognizer rec;
    private boolean local, noNet;
    private String partial = "";

    Voice(Activity app, Out out) {
        this.app = app;
        this.out = out;
    }

    private Intent intent(ArrayList<String> names) {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, app.getPackageName())
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, local || noNet);
        if (Build.VERSION.SDK_INT >= 33 && names != null) i.putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, names);
        return i;
    }

    private static boolean hasRu(List<String> l) {
        for (String s : l) if (s.toLowerCase(java.util.Locale.ROOT).startsWith("ru")) return true;
        return false;
    }

    private boolean onDevice() {
        return Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(app);
    }

    void check() {
        if (!SpeechRecognizer.isRecognitionAvailable(app) && !onDevice()) out.send("state", "none");
        else if (onDevice()) support(false);
    }

    /** Узнаёт, скачан ли русский язык, и при need начинает загрузку. */
    @TargetApi(33)
    private void support(boolean need) {
        SpeechRecognizer r = SpeechRecognizer.createOnDeviceSpeechRecognizer(app);
        r.checkRecognitionSupport(intent(null), app.getMainExecutor(), new RecognitionSupportCallback() {
            @Override
            public void onSupportResult(RecognitionSupport s) {
                local = hasRu(s.getInstalledOnDeviceLanguages());
                if (local) out.send("state", "on");
                else if (hasRu(s.getPendingOnDeviceLanguages())) out.send("state", "load");
                else if (need && hasRu(s.getSupportedOnDeviceLanguages())) {
                    r.triggerModelDownload(intent(null));
                    out.send("state", "load");
                } else {
                    out.send("state", "off");
                    if (need) openSettings();
                }
                r.destroy();
            }

            @Override
            public void onError(int e) {
                r.destroy();
                if (need) openSettings();
            }
        });
    }

    void download() {
        if (onDevice()) support(true);
        else openSettings();
    }

    private void openSettings() {
        out.send("toast", "Выберите голосовой ввод Google и скачайте русский язык для работы офлайн");
        try {
            app.startActivity(new Intent(android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            out.send("toast", "Откройте настройки телефона: Язык и ввод, Голосовой ввод");
        }
    }

    void start(ArrayList<String> names) {
        cancel();
        partial = "";
        boolean any = SpeechRecognizer.isRecognitionAvailable(app);
        if (!any && !local) {
            out.send("error", "На этом телефоне нет распознавания речи. Напишите фразу текстом");
            return;
        }
        rec = local && Build.VERSION.SDK_INT >= 33 ? SpeechRecognizer.createOnDeviceSpeechRecognizer(app)
                : SpeechRecognizer.createSpeechRecognizer(app);
        rec.setRecognitionListener(this);
        rec.startListening(intent(names));
    }

    void stop() {
        if (rec != null) rec.stopListening();
    }

    void cancel() {
        if (rec == null) return;
        rec.destroy();
        rec = null;
    }

    private static String first(Bundle b) {
        ArrayList<String> l = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return l == null || l.isEmpty() || l.get(0) == null ? "" : l.get(0);
    }

    @Override
    public void onPartialResults(Bundle b) {
        String t = first(b);
        if (!t.isEmpty()) out.send("partial", partial = t);
    }

    @Override
    public void onResults(Bundle b) {
        String t = first(b);
        cancel();
        if (!local) noNet = false;
        out.send("final", t.isEmpty() ? partial : t);
    }

    @Override
    public void onError(int e) {
        cancel();
        String m;
        switch (e) {
            case SpeechRecognizer.ERROR_NO_MATCH:
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                m = "Не расслышал. Нажмите ещё раз и говорите ближе к телефону";
                break;
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
            case SpeechRecognizer.ERROR_SERVER:
                noNet = true; // следующая попытка пойдёт через скачанный язык, если он есть
                m = "Нет интернета. Попробуйте ещё раз или скачайте русский язык: Ещё, Настройки, Голос без интернета";
                break;
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                m = "Нет доступа к микрофону";
                break;
            case 12: // язык не поддерживается
            case 13: // язык не скачан
                local = false;
                noNet = false;
                m = "Русский язык для голоса не скачан: Ещё, Настройки, Голос без интернета";
                break;
            default:
                m = "Голос сейчас не сработал. Попробуйте ещё раз или напишите фразу";
        }
        out.send("error", m);
    }

    @Override
    public void onReadyForSpeech(Bundle b) {
        out.send("ready", "");
    }

    @Override
    public void onBeginningOfSpeech() {
    }

    @Override
    public void onRmsChanged(float v) {
    }

    @Override
    public void onBufferReceived(byte[] b) {
    }

    @Override
    public void onEndOfSpeech() {
    }

    @Override
    public void onEvent(int t, Bundle b) {
    }
}
