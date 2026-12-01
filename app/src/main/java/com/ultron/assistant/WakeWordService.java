package com.ultron.assistant;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import java.util.ArrayList;
import java.util.Locale;

public class WakeWordService extends Service {
    public static final String ACTION_START = "com.ultron.assistant.WAKE_START";
    private static final String CHANNEL_ID = "ultron_wake_channel";
    private static final int FOREGROUND_ID = 7101;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SpeechRecognizer recognizer;
    private PowerManager.WakeLock wakeLock;
    private boolean listening = false;
    private boolean destroyed = false;
    private boolean wakeDetectedInUtterance = false;
    private boolean waitingForCommand = false;
    private long lastWakeTime = 0L;

    @Override public void onCreate() {
        super.onCreate();
        createChannel();
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ULTRON:WakeWord");
            wakeLock.acquire();
        }
        startForeground(FOREGROUND_ID, buildNotification("Listening for Hey ULTRON"));
        SharedPreferences prefs = getSharedPreferences("ultron", MODE_PRIVATE);
        prefs.edit().putBoolean("wake_service_active", true).apply();
        startRecognition();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "ULTRON Wake Word", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Ongoing microphone listening status for Hey ULTRON");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification(String text) {
        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        open.putExtra("wake_notification", true);
        String command = getSharedPreferences("ultron", MODE_PRIVATE).getString("wake_command", "");
        if (command != null && !command.isEmpty()) open.putExtra("wake_command", command);
        PendingIntent pending = PendingIntent.getActivity(this, 7102, open,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        return builder.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("ULTRON active")
            .setContentText(text)
            .setContentIntent(pending)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build();
    }

    private void updateNotification(String text) {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) manager.notify(FOREGROUND_ID, buildNotification(text));
    }

    private void startRecognition() {
        if (destroyed || listening) return;
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            updateNotification("Speech recognition unavailable on this phone");
            return;
        }
        try {
            if (recognizer == null) {
                recognizer = SpeechRecognizer.createSpeechRecognizer(this);
                recognizer.setRecognitionListener(new RecognitionListener() {
                    @Override public void onReadyForSpeech(android.os.Bundle params) { listening = true; }
                    @Override public void onBeginningOfSpeech() { }
                    @Override public void onRmsChanged(float rmsdB) { }
                    @Override public void onBufferReceived(byte[] buffer) { }
                    @Override public void onEndOfSpeech() { listening = false; }
                    @Override public void onError(int error) {
                        listening = false;
                        scheduleRestart(1200);
                    }
                    @Override public void onResults(android.os.Bundle results) {
                        listening = false;
                        ArrayList<String> matches = results == null ? null
                            : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                        String spoken = matches == null || matches.isEmpty() ? "" : matches.get(0);
                        processRecognizedText(spoken);
                        scheduleRestart(500);
                    }
                    @Override public void onPartialResults(android.os.Bundle partialResults) {
                        ArrayList<String> matches = partialResults == null ? null
                            : partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                        if (!wakeDetectedInUtterance && matches != null && !matches.isEmpty()
                                && isWakePhrase(matches.get(0))) {
                            wakeDetectedInUtterance = true;
                        }
                    }
                    @Override public void onEvent(int eventType, android.os.Bundle params) { }
                });
            }
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN");
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN");
            intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
            wakeDetectedInUtterance = false;
            listening = true;
            recognizer.startListening(intent);
        } catch (Exception e) {
            listening = false;
            scheduleRestart(2000);
        }
    }

    private boolean isWakePhrase(String text) {
        if (text == null) return false;
        String s = text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
        return s.contains("heyultron") || s.contains("heyultra") || s.contains("heyaltar")
            || s.contains("हेअल्ट्रॉन") || s.contains("हेअल्ट्रोन")
            || s.equals("ultron") || s.equals("अल्ट्रॉन") || s.equals("अल्ट्रोन");
    }

    private void processRecognizedText(String spoken) {
        String text = spoken == null ? "" : spoken.trim();
        if (waitingForCommand) {
            if (!text.isEmpty() && !isWakePhrase(text)) {
                getSharedPreferences("ultron", MODE_PRIVATE).edit()
                    .putString("wake_command", text).apply();
                updateNotification("Command heard: " + text + " • Tap to open ULTRON");
                waitingForCommand = false;
            }
            return;
        }
        if (wakeDetectedInUtterance || isWakePhrase(text)) {
            long now = System.currentTimeMillis();
            if (now - lastWakeTime > 5000) {
                lastWakeTime = now;
                waitingForCommand = true;
                getSharedPreferences("ultron", MODE_PRIVATE).edit().putString("wake_command", "").apply();
                updateNotification("Hey ULTRON heard • Say your command");
            }
        }
    }

    private void scheduleRestart(long delay) {
        handler.removeCallbacksAndMessages(null);
        handler.postDelayed(() -> {
            if (!destroyed && !listening) startRecognition();
        }, delay);
    }

    @Override public void onDestroy() {
        destroyed = true;
        handler.removeCallbacksAndMessages(null);
        if (recognizer != null) {
            try { recognizer.cancel(); recognizer.destroy(); } catch (Exception ignored) { }
            recognizer = null;
        }
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        getSharedPreferences("ultron", MODE_PRIVATE).edit()
            .putBoolean("wake_service_active", false).apply();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
