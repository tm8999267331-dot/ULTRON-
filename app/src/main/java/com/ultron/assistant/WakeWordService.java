package com.ultron.assistant;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;

import com.k2fsa.sherpa.onnx.FeatureConfig;
import com.k2fsa.sherpa.onnx.KeywordSpotter;
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig;
import com.k2fsa.sherpa.onnx.KeywordSpotterResult;
import com.k2fsa.sherpa.onnx.OnlineModelConfig;
import com.k2fsa.sherpa.onnx.OnlineStream;
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig;

import java.util.ArrayList;
import java.util.Locale;

public class WakeWordService extends Service {
    public static final String ACTION_START = "com.ultron.assistant.WAKE_START";
    private static final String TAG = "ULTRON-Wake";
    private static final String CHANNEL_ID = "ultron_wake_channel";
    private static final int FOREGROUND_ID = 7101;
    private static final int SAMPLE_RATE = 16000;
    private static final int CHUNK_SAMPLES = 1600;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private volatile boolean running = false;
    private volatile boolean destroyed = false;
    private Thread audioThread;
    private AudioRecord audioRecord;
    private KeywordSpotter keywordSpotter;
    private OnlineStream keywordStream;
    private SpeechRecognizer commandRecognizer;
    private PowerManager.WakeLock wakeLock;

    @Override public void onCreate() {
        super.onCreate();
        createChannel();
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ULTRON:OfflineWakeWord");
            wakeLock.acquire();
        }
        startForeground(FOREGROUND_ID, buildNotification("Offline wake-word engine starting"));
        getSharedPreferences("ultron", MODE_PRIVATE).edit()
            .putBoolean("wake_service_active", true).apply();
        startOfflineWakeWord();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "ULTRON Voice Assistant", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("ULTRON hands-free voice assistant is active");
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
            .setContentTitle("ULTRON hands-free active")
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

    private void startOfflineWakeWord() {
        if (destroyed || running) return;
        try {
            updateNotification("Loading offline Hey ULTRON model");
            OnlineTransducerModelConfig transducer = new OnlineTransducerModelConfig();
            transducer.setEncoder("kws/encoder.onnx");
            transducer.setDecoder("kws/decoder.onnx");
            transducer.setJoiner("kws/joiner.onnx");

            OnlineModelConfig model = new OnlineModelConfig();
            model.setTransducer(transducer);
            model.setTokens("kws/tokens.txt");
            model.setNumThreads(1);
            model.setProvider("cpu");
            model.setModelType("zipformer2");

            KeywordSpotterConfig config = new KeywordSpotterConfig();
            config.setFeatConfig(new FeatureConfig(SAMPLE_RATE, 80, 0f));
            config.setModelConfig(model);
            config.setMaxActivePaths(4);
            config.setKeywordsFile("kws/keywords.txt");
            config.setKeywordsScore(2.0f);
            config.setKeywordsThreshold(0.25f);
            config.setNumTrailingBlanks(1);

            keywordSpotter = new KeywordSpotter(getAssets(), config);
            // Use the keywords file configured above; do not re-parse its token lines as custom keywords.
            keywordStream = keywordSpotter.createStream("");
            int minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (minBuffer <= 0) throw new IllegalStateException("Microphone buffer unavailable: " + minBuffer);
            audioRecord = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                Math.max(minBuffer * 2, CHUNK_SAMPLES * 4));
            if (audioRecord.getState() != AudioRecord.STATE_INITIALIZED) {
                throw new IllegalStateException("Microphone could not start");
            }
            audioRecord.startRecording();
            running = true;
            updateNotification("Listening offline for Hey ULTRON");
            audioThread = new Thread(this::recordAndDetect, "ULTRON-Offline-KWS");
            audioThread.start();
        } catch (Throwable e) {
            Log.e(TAG, "Offline wake-word initialisation failed", e);
            updateNotification("Wake-word setup failed: " + e.getMessage());
            cleanupAudioAndModel();
        }
    }

    private void recordAndDetect() {
        short[] pcm = new short[CHUNK_SAMPLES];
        long diagnosticSamples = 0;
        double diagnosticSquares = 0.0;
        int diagnosticPeak = 0;
        long totalAudioSamples = 0;
        long readyChecks = 0;
        long decodeCalls = 0;
        long emptyKeywordResults = 0;
        long lastDiagnosticMs = android.os.SystemClock.elapsedRealtime();
        while (running && !destroyed) {
            AudioRecord recorder = audioRecord;
            if (recorder == null) break;
            int count = recorder.read(pcm, 0, pcm.length);
            if (count < 0) {
                Log.e(TAG, "AudioRecord.read failed: " + count);
                running = false;
                handler.post(() -> {
                    updateNotification("Microphone read failed (" + count + ")");
                    cleanupAudioAndModel();
                });
                return;
            }
            if (count == 0) continue;
            for (int i = 0; i < count; i++) {
                int magnitude = Math.abs((int) pcm[i]);
                if (magnitude > diagnosticPeak) diagnosticPeak = magnitude;
                diagnosticSquares += (double) pcm[i] * (double) pcm[i];
            }
            diagnosticSamples += count;
            totalAudioSamples += count;
            long nowMs = android.os.SystemClock.elapsedRealtime();
            if (nowMs - lastDiagnosticMs >= 5000) {
                final double rms = diagnosticSamples == 0 ? 0.0
                    : Math.sqrt(diagnosticSquares / diagnosticSamples);
                final int peak = diagnosticPeak;
                final int rmsPcm = (int) Math.round(rms);
                Log.i(TAG, "PIPELINE: audioSamples=" + totalAudioSamples
                    + " readyChecks=" + readyChecks + " decodeCalls=" + decodeCalls
                    + " emptyResults=" + emptyKeywordResults + " rms=" + rmsPcm + " peak=" + peak);
                final long audioTotal = totalAudioSamples;
                final long readyTotal = readyChecks;
                final long decodeTotal = decodeCalls;
                final long emptyTotal = emptyKeywordResults;
                handler.post(() -> updateNotification("KWS diag • audio " + audioTotal
                    + " • ready " + readyTotal + " • decode " + decodeTotal
                    + " • empty " + emptyTotal + " • RMS " + rmsPcm));
                diagnosticSamples = 0;
                diagnosticSquares = 0.0;
                diagnosticPeak = 0;
                lastDiagnosticMs = nowMs;
            }
            float[] samples = new float[count];
            for (int i = 0; i < count; i++) samples[i] = pcm[i] / 32768.0f;
            try {
                OnlineStream stream = keywordStream;
                KeywordSpotter spotter = keywordSpotter;
                if (stream == null || spotter == null) break;
                stream.acceptWaveform(samples, SAMPLE_RATE);
                while (spotter.isReady(stream)) {
                    readyChecks++;
                    spotter.decode(stream);
                    decodeCalls++;
                    KeywordSpotterResult result = spotter.getResult(stream);
                    String detected = result.getKeyword();
                    if (detected != null && !detected.trim().isEmpty()) {
                        Log.i(TAG, "WAKE DETECTED keyword=" + detected);
                        updateNotification("Wake word detected: " + detected);
                        spotter.reset(stream);
                        running = false;
                        handler.post(this::onWakeWordDetected);
                        return;
                    } else {
                        emptyKeywordResults++;
                    }
                }
            } catch (Throwable e) {
                Log.e(TAG, "Keyword detection failed", e);
                running = false;
                handler.post(() -> {
                    updateNotification("Offline wake-word engine stopped");
                    cleanupAudioAndModel();
                });
                return;
            }
        }
    }

    private void onWakeWordDetected() {
        if (destroyed) return;
        updateNotification("Hey ULTRON detected • Listening for your command");
        cleanupAudioAndModel();
        handler.postDelayed(this::startCommandRecognition, 350);
    }

    private void startCommandRecognition() {
        if (destroyed) return;
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            updateNotification("Wake word heard, but speech recognition is unavailable");
            restartWakeWordLater(2500);
            return;
        }
        try {
            commandRecognizer = SpeechRecognizer.createSpeechRecognizer(this);
            commandRecognizer.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(android.os.Bundle params) {
                    updateNotification("I'm listening, Boss • Say your command");
                }
                @Override public void onBeginningOfSpeech() { }
                @Override public void onRmsChanged(float rmsdB) { }
                @Override public void onBufferReceived(byte[] buffer) { }
                @Override public void onEndOfSpeech() {
                    updateNotification("Processing your command");
                }
                @Override public void onError(int error) {
                    Log.w(TAG, "Command speech error: " + error);
                    releaseCommandRecognizer();
                    restartWakeWordLater(1800);
                }
                @Override public void onResults(android.os.Bundle results) {
                    ArrayList<String> matches = results == null ? null
                        : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    String command = matches == null || matches.isEmpty() ? "" : matches.get(0).trim();
                    releaseCommandRecognizer();
                    if (!command.isEmpty()) {
                        getSharedPreferences("ultron", MODE_PRIVATE).edit()
                            .putString("wake_command", command).apply();
                        updateNotification("Command received • Opening ULTRON");
                        openForCommand(command);
                    } else {
                        restartWakeWordLater(1500);
                    }
                }
                @Override public void onPartialResults(android.os.Bundle partialResults) { }
                @Override public void onEvent(int eventType, android.os.Bundle params) { }
            });
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN");
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN");
            intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
            intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
            commandRecognizer.startListening(intent);
        } catch (Throwable e) {
            Log.e(TAG, "Could not start command recognition", e);
            releaseCommandRecognizer();
            restartWakeWordLater(2000);
        }
    }

    private void openForCommand(String command) {
        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        open.putExtra("wake_notification", true);
        open.putExtra("wake_command", command);
        try {
            startActivity(open);
        } catch (Throwable e) {
            Log.w(TAG, "Android blocked background activity launch; command remains in notification", e);
            updateNotification("Command heard: " + command + " • Tap to continue");
        }
        restartWakeWordLater(4500);
    }

    private void restartWakeWordLater(long delay) {
        handler.postDelayed(() -> {
            if (!destroyed && !running) startOfflineWakeWord();
        }, delay);
    }

    private void releaseCommandRecognizer() {
        SpeechRecognizer recognizer = commandRecognizer;
        commandRecognizer = null;
        if (recognizer != null) {
            try { recognizer.cancel(); } catch (Exception ignored) { }
            try { recognizer.destroy(); } catch (Exception ignored) { }
        }
    }

    private void cleanupAudioAndModel() {
        running = false;
        AudioRecord recorder = audioRecord;
        audioRecord = null;
        if (recorder != null) {
            try { recorder.stop(); } catch (Exception ignored) { }
            try { recorder.release(); } catch (Exception ignored) { }
        }
        OnlineStream stream = keywordStream;
        keywordStream = null;
        if (stream != null) {
            try { stream.release(); } catch (Exception ignored) { }
        }
        KeywordSpotter spotter = keywordSpotter;
        keywordSpotter = null;
        if (spotter != null) {
            try { spotter.release(); } catch (Exception ignored) { }
        }
    }

    @Override public void onDestroy() {
        destroyed = true;
        handler.removeCallbacksAndMessages(null);
        running = false;
        releaseCommandRecognizer();
        cleanupAudioAndModel();
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        getSharedPreferences("ultron", MODE_PRIVATE).edit()
            .putBoolean("wake_service_active", false).apply();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
