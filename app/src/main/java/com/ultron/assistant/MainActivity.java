package com.ultron.assistant;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private LinearLayout messages;
    private EditText input;
    private TextToSpeech tts;
    private SharedPreferences prefs;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final int SPEECH = 42;

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("ultron", MODE_PRIVATE);
        buildUi();
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) tts.setLanguage(new Locale("hi", "IN"));
        });
        addMessage("ULTRON ready, Boss! Main apps khol sakta hoon aur basic phone commands samajh sakta hoon. AI chat ke liye abhi API key chahiye.", false);
    }

    private TextView text(String s, int size) {
        TextView v = new TextView(this);
        v.setText(s); v.setTextSize(size); v.setTextColor(0xffeaf2ff);
        v.setPadding(14, 10, 14, 10); return v;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(1); root.setPadding(16,18,16,12); root.setBackgroundColor(0xff07111f);
        TextView head = text("ULTRON  //  ASSISTANT",22);
        head.setGravity(Gravity.CENTER); head.setTextColor(0xff56d9ff); root.addView(head);
        TextView sub = text("Hindi • English • Voice • Phone actions",13);
        sub.setGravity(Gravity.CENTER); root.addView(sub);
        Button settings = new Button(this); settings.setText("⚙ AI SETTINGS"); root.addView(settings);
        settings.setOnClickListener(v -> showSettings());
        ScrollView scroll = new ScrollView(this);
        messages = new LinearLayout(this); messages.setOrientation(1); scroll.addView(messages);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout bar = new LinearLayout(this); bar.setOrientation(0);
        input = new EditText(this); input.setSingleLine(true); input.setHint("Boss, type here...");
        input.setTextColor(-1); input.setHintTextColor(0xff91a4bd);
        bar.addView(input,new LinearLayout.LayoutParams(0,-2,1));
        Button mic = new Button(this); mic.setText("🎙"); bar.addView(mic); mic.setOnClickListener(v -> listen());
        Button send = new Button(this); send.setText("SEND"); bar.addView(send); send.setOnClickListener(v -> send());
        root.addView(bar); setContentView(root);
    }

    private void addMessage(String s, boolean user) {
        TextView v = text((user ? "YOU  ›  " : "ULTRON  ›  ") + s,16);
        v.setBackgroundColor(user ? 0xff183653 : 0xff11283b);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1,-2);
        p.setMargins(0,8,0,8); messages.addView(v,p);
    }

    private void speak(String s) {
        if (tts != null) tts.speak(s, TextToSpeech.QUEUE_FLUSH, null, "ultron_reply");
    }

    private boolean hasAny(String s, String... words) {
        for (String w : words) if (s.contains(w)) return true;
        return false;
    }

    private void launchApp(String packageName, String appName) {
        Intent launch = getPackageManager().getLaunchIntentForPackage(packageName);
        if (launch == null) {
            String msg = appName + " app phone mein nahi mila.";
            addMessage(msg,false); speak(msg); return;
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(launch);
        String msg = appName + " khol raha hoon, Boss.";
        addMessage(msg,false); speak(msg);
    }

    // Basic offline Android actions: these do not require an AI API key.
    private boolean handlePhoneCommand(String q) {
        String s = q.toLowerCase(Locale.ROOT).trim();
        if (hasAny(s,"youtube kholo","open youtube","youtube khol","यूट्यूब खोल")) {
            launchApp("com.google.android.youtube","YouTube"); return true;
        }
        if (hasAny(s,"whatsapp kholo","open whatsapp","whatsapp khol","व्हाट्सएप खोल")) {
            launchApp("com.whatsapp","WhatsApp"); return true;
        }
        if (hasAny(s,"chrome kholo","open chrome","browser kholo","ब्राउज़र खोल")) {
            launchApp("com.android.chrome","Chrome"); return true;
        }
        if (hasAny(s,"maps kholo","open maps","google maps kholo","मैप खोल")) {
            launchApp("com.google.android.apps.maps","Google Maps"); return true;
        }
        if (hasAny(s,"camera kholo","open camera","कैमरा खोल")) {
            try { startActivity(new Intent(MediaStore.ACTION_IMAGE_CAPTURE)); }
            catch (Exception e) { addMessage("Camera open nahi ho paya.",false); }
            return true;
        }
        if (hasAny(s,"settings kholo","open settings","setting kholo","सेटिंग खोल")) {
            startActivity(new Intent(Settings.ACTION_SETTINGS)); return true;
        }
        if (hasAny(s,"phone kholo","dialer kholo","open phone","open dialer")) {
            startActivity(new Intent(Intent.ACTION_DIAL)); return true;
        }
        if (s.startsWith("call ") || s.startsWith("dial ") || s.startsWith("number ")) {
            String number = q.replaceAll("[^0-9+]","");
            if (number.length() >= 8) {
                Intent dial = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + number));
                startActivity(dial);
                String msg = "Number dialer mein ready hai. Call karne se pehle check kar lena, Boss.";
                addMessage(msg,false); speak(msg);
            } else {
                String msg = "Boss, number ke saath bolo. Main dialer khol dunga.";
                addMessage(msg,false); speak(msg);
            }
            return true;
        }
        if (hasAny(s,"time kya hai","what time is it","current time")) {
            String msg = "Abhi time " + new java.text.SimpleDateFormat("hh:mm a",Locale.getDefault()).format(new Date()) + " hai.";
            addMessage(msg,false); speak(msg); return true;
        }
        return false;
    }

    private void listen() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},7); return;
        }
        try {
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE,"hi-IN");
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE,"hi-IN");
            startActivityForResult(i,SPEECH);
        } catch (Exception e) { addMessage("Voice recognition is not available on this phone.",false); }
    }

    @Override protected void onActivityResult(int r,int c,Intent d) {
        super.onActivityResult(r,c,d);
        if (r == SPEECH && c == RESULT_OK && d != null) {
            ArrayList<String> a = d.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (a != null && !a.isEmpty()) { input.setText(a.get(0)); send(); }
        }
    }

    private void send() {
        String q = input.getText().toString().trim();
        if (q.isEmpty()) return;
        input.setText(""); addMessage(q,true);
        if (handlePhoneCommand(q)) return;

        String endpoint = prefs.getString("endpoint","https://api.openai.com/v1/chat/completions");
        String key = prefs.getString("key","");
        String model = prefs.getString("model","gpt-4o-mini");
        if (key.isEmpty()) {
            String msg = "Phone command samajh nahi aaya. App kholne ke liye bolo: YouTube kholo, WhatsApp kholo, Camera kholo, Settings kholo. AI chat ke liye AI SETTINGS mein API key chahiye.";
            addMessage(msg,false); speak(msg); return;
        }
        addMessage("Thinking...",false);
        worker.execute(() -> {
            String answer;
            try {
                JSONObject body = new JSONObject(); body.put("model",model);
                JSONArray arr = new JSONArray();
                arr.put(new JSONObject().put("role","system").put("content","You are ULTRON, a helpful Hindi and English voice assistant. Be concise and respectful."));
                arr.put(new JSONObject().put("role","user").put("content",q)); body.put("messages",arr);
                HttpURLConnection con = (HttpURLConnection)new URL(endpoint).openConnection();
                con.setRequestMethod("POST"); con.setConnectTimeout(20000); con.setReadTimeout(60000);
                con.setDoOutput(true); con.setRequestProperty("Content-Type","application/json");
                con.setRequestProperty("Authorization","Bearer "+key);
                try (OutputStream os = con.getOutputStream()) { os.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
                int code = con.getResponseCode();
                InputStream is = code < 400 ? con.getInputStream() : con.getErrorStream();
                ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] buffer = new byte[4096]; int count;
                while ((count=is.read(buffer))!=-1) out.write(buffer,0,count);
                JSONObject res = new JSONObject(out.toString("UTF-8"));
                if (code >= 400) throw new Exception(res.optString("error",res.toString()));
                answer = res.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content");
                con.disconnect();
            } catch (Exception e) { answer = "Connection/API error: " + e.getMessage(); }
            final String reply = answer;
            runOnUiThread(() -> { addMessage(reply,false); speak(reply); });
        });
    }

    private void showSettings() {
        LinearLayout box = new LinearLayout(this); box.setOrientation(1); box.setPadding(20,10,20,10);
        EditText ep = new EditText(this); ep.setSingleLine(); ep.setHint("API endpoint URL");
        ep.setText(prefs.getString("endpoint","https://api.openai.com/v1/chat/completions")); box.addView(ep);
        EditText key = new EditText(this); key.setSingleLine(); key.setHint("API key (required for online AI)");
        key.setInputType(129); key.setText(prefs.getString("key","")); box.addView(key);
        EditText model = new EditText(this); model.setSingleLine(); model.setHint("Model name");
        model.setText(prefs.getString("model","gpt-4o-mini")); box.addView(model);
        new android.app.AlertDialog.Builder(this).setTitle("ULTRON AI SETTINGS")
            .setMessage("Compatible chat-completions API details").setView(box)
            .setNegativeButton("CANCEL",null)
            .setPositiveButton("SAVE",(d,w)->{
                prefs.edit().putString("endpoint",ep.getText().toString().trim())
                    .putString("key",key.getText().toString().trim())
                    .putString("model",model.getText().toString().trim()).apply();
                Toast.makeText(this,"Settings saved",Toast.LENGTH_SHORT).show();
            }).show();
    }

    @Override protected void onDestroy() {
        if (tts != null) tts.shutdown(); worker.shutdown(); super.onDestroy();
    }
}
