package com.ultron.assistant;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.icu.text.Transliterator;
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

    private int dp(float v) { return (int)(v * getResources().getDisplayMetrics().density + 0.5f); }

    private android.graphics.drawable.GradientDrawable shape(int color, int strokeColor, int strokeWidth, int radius) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(color); d.setCornerRadius(dp(radius));
        if (strokeWidth > 0) d.setStroke(dp(strokeWidth), strokeColor);
        return d;
    }

    private TextView text(String s, int size) {
        TextView v = new TextView(this);
        v.setText(s); v.setTextSize(size); v.setTextColor(0xffeaf6ff);
        v.setPadding(dp(14), dp(10), dp(14), dp(10));
        return v;
    }

    private Button styledButton(String label, boolean primary) {
        Button b = new Button(this);
        b.setText(label); b.setTextSize(12); b.setAllCaps(false);
        b.setTextColor(primary ? 0xffffffff : 0xffffb3b3);
        b.setBackground(shape(primary ? 0xffff3030 : 0xff10283a, 0xffb31217, 1, 24));
        b.setPadding(dp(14), dp(5), dp(14), dp(5));
        return b;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(1); root.setPadding(dp(18),dp(18),dp(18),dp(12));
        root.setBackgroundColor(0xff080808);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout brand = new LinearLayout(this); brand.setOrientation(1);
        TextView title = text("U L T R O N",23); title.setTextColor(0xffff3434); title.setTypeface(null,1);
        TextView sub = text("PERSONAL AI SYSTEM  •  V1.0",9); sub.setTextColor(0xffa88a8a);
        brand.addView(title); brand.addView(sub);
        header.addView(brand,new LinearLayout.LayoutParams(0,-2,1));
        Button settings = styledButton("⚙  SETTINGS",false); header.addView(settings);
        settings.setOnClickListener(v -> showSettings());
        root.addView(header);

        TextView line = text("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━",9);
        line.setTextColor(0xff5c1010); line.setGravity(Gravity.CENTER); root.addView(line);

        LinearLayout status = new LinearLayout(this); status.setGravity(Gravity.CENTER);
        TextView online = text("● SYSTEM READY",10); online.setTextColor(0xffff4a4a);
        TextView mode = text("  •  VOICE ENABLED",10); mode.setTextColor(0xffd18b8b);
        status.addView(online); status.addView(mode); root.addView(status);

        LinearLayout reactorArea = new LinearLayout(this);
        reactorArea.setOrientation(1); reactorArea.setGravity(Gravity.CENTER);
        reactorArea.setPadding(0,dp(10),0,dp(10));
        TextView reactor = text("U",42); reactor.setGravity(Gravity.CENTER);
        reactor.setTextColor(0xffff5555); reactor.setTypeface(null,1);
        reactor.setBackground(shape(0xff210909,0xffff2929,3,100));
        reactor.setElevation(dp(8));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(dp(94),dp(94));
        rp.setMargins(0,dp(3),0,dp(5)); reactorArea.addView(reactor,rp);
        TextView listenLabel = text("TAP THE CORE TO SPEAK",10);
        listenLabel.setTextColor(0xffd08080); reactorArea.addView(listenLabel);
        root.addView(reactorArea);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        messages = new LinearLayout(this); messages.setOrientation(1);
        messages.setPadding(dp(2),dp(4),dp(2),dp(8)); scroll.addView(messages);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));

        LinearLayout composer = new LinearLayout(this);
        composer.setGravity(Gravity.CENTER_VERTICAL);
        composer.setPadding(dp(7),dp(5),dp(5),dp(5));
        composer.setBackground(shape(0xff160b0b,0xff6e1717,1,28));
        input = new EditText(this); input.setSingleLine(true);
        input.setTextColor(0xffeffaff); input.setHintTextColor(0xff9b7777);
        input.setHint("Message ULTRON...");
        input.setTextSize(14); input.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        composer.addView(input,new LinearLayout.LayoutParams(0,dp(48),1));
        Button mic = styledButton("🎙",false); composer.addView(mic);
        mic.setOnClickListener(v -> listen());
        Button send = styledButton("➤",true); composer.addView(send);
        send.setOnClickListener(v -> send());
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1,-2);
        cp.setMargins(0,dp(8),0,0); root.addView(composer,cp);
        setContentView(root);
        reactor.setOnClickListener(v -> listen());
    }

    private void addMessage(String s, boolean user) {
        TextView v = text((user ? "YOU  /  " : "ULTRON  /  ") + s,14);
        v.setTextColor(user ? 0xffffdddd : 0xffe8f5ff);
        v.setBackground(shape(user ? 0xff3a1010 : 0xff1d0b0b,
                user ? 0xff9f2020 : 0xff5c1010, 1, 18));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                user ? (int)(getResources().getDisplayMetrics().widthPixels * .84f) : -1,-2);
        p.gravity = user ? Gravity.RIGHT : Gravity.LEFT;
        p.setMargins(0,dp(5),0,dp(5)); messages.addView(v,p);
    }

    private void speak(String s) {
        if (tts != null) tts.speak(s, TextToSpeech.QUEUE_FLUSH, null, "ultron_reply");
    }

    private boolean hasAny(String s, String... words) {
        for (String w : words) if (s.contains(w)) return true;
        return false;
    }

    private String cleanCommand(String q) {
        String s = q.toLowerCase(Locale.ROOT).trim();
        String[] remove = {"please","open","launch","start","khol do","khol","kholo"," खोलो"," खोल"," खोल दे","chalu karo","chalu kar","app","application","please ","ओपन करो","ओपन","खोल दो","खोलो","खोल","करो"};
        for (String word : remove) s = s.replace(word, " ");
        s = s.replaceAll("[^\\p{L}\\p{N}]+", " ").trim().replaceAll("\\s+", " ");
        // Hindi speech recognition may split or miss characters in WhatsApp.
        String compactHindi = s.replace(" ", "");
        if (compactHindi.contains("व्हाट्सएप") || compactHindi.contains("व्हाट्सऐप") || compactHindi.contains("वहटसएप") || compactHindi.contains("वाट्सएप") || compactHindi.contains("व्हाटसएप")) s = "whatsapp";
        // YouTube is commonly transcribed in several short Hindi spellings.
        else if (compactHindi.contains("यूट्यूब") || compactHindi.contains("युट्यूब") || compactHindi.contains("युटुब") || compactHindi.contains("यूटुब") || compactHindi.contains("यूटूब")) s = "youtube";
        // Common Hindi speech-recognition spellings mapped to launcher labels.
        else if (s.equals("व्हाट्सएप") || s.equals("व्हाट्स ऐप")) s = "whatsapp";
        else if (s.equals("इंस्टाग्राम")) s = "instagram";
        else if (s.equals("फेसबुक")) s = "facebook";
        else if (s.equals("क्रोम")) s = "chrome";
        else if (s.equals("गूगल मैप्स") || s.equals("मैप")) s = "maps";
        else if (s.equals("टेलीग्राम")) s = "telegram";
        return s;
    }

    // Convert Hindi speech text to a comparable Latin sound form.
    private String phoneticKey(String value) {
        String s = value == null ? "" : value.toLowerCase(Locale.ROOT).trim();
        try {
            s = Transliterator.getInstance("Devanagari-Latin; Latin-ASCII").transliterate(s);
        } catch (Exception ignored) { }
        s = s.replaceAll("[^a-z0-9]", "");
        // Vowels are often inserted or dropped by Hindi speech recognition.
        return s.replaceAll("[aeiou]", "");
    }

    private int editDistance(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] swap = prev; prev = cur; cur = swap;
        }
        return prev[b.length()];
    }

    private boolean launchInstalledApp(String requestedName) {
        Intent query = new Intent(Intent.ACTION_MAIN);
        query.addCategory(Intent.CATEGORY_LAUNCHER);
        List<android.content.pm.ResolveInfo> apps =
            getPackageManager().queryIntentActivities(query, 0);
        String wanted = cleanCommand(requestedName);
        android.content.pm.ResolveInfo best = null;
        int bestScore = 0;

        for (android.content.pm.ResolveInfo info : apps) {
            if (info.activityInfo == null) continue;
            String pkg = info.activityInfo.packageName;
            if (pkg.equals(getPackageName())) continue;
            String label = info.loadLabel(getPackageManager()).toString();
            String normalizedLabel = cleanCommand(label);
            String normalizedPackage = cleanCommand(pkg.replace('.', ' '));
            int score = 0;
            if (normalizedLabel.equals(wanted)) score = 100;
            else if (normalizedLabel.startsWith(wanted) || wanted.startsWith(normalizedLabel)) score = 80;
            else if (normalizedLabel.contains(wanted) || wanted.contains(normalizedLabel)) score = 60;
            else if (normalizedPackage.contains(wanted)) score = 40;

            // Fuzzy phonetic match handles Hindi ASR spellings such as "इसट गरम" for Instagram.
            String wantedSound = phoneticKey(wanted);
            String labelSound = phoneticKey(label);
            String packageSound = phoneticKey(pkg.replace('.', ' '));
            // Match the spoken name phonetically against every installed app label/package.
            // This is language-agnostic: Hindi, English and common ASR spelling variations
            // are transliterated to sound keys, so apps do not need one hard-coded alias each.
            if (wantedSound.length() >= 2) {
                int labelDistance = editDistance(wantedSound, labelSound);
                int packageDistance = editDistance(wantedSound, packageSound);
                if (labelDistance == 0) score = Math.max(score, 90);
                else if (labelDistance <= 1 && wantedSound.length() >= 3) score = Math.max(score, 75);
                else if (labelDistance <= 2 && wantedSound.length() >= 6) score = Math.max(score, 55);
                if (packageDistance == 0) score = Math.max(score, 80);
                else if (packageDistance <= 1 && wantedSound.length() >= 4) score = Math.max(score, 65);
            }

            // Prefer the regular WhatsApp app when the user simply says "WhatsApp".
            if (wanted.equals("whatsapp") && pkg.equals("com.whatsapp")) score += 10;
            if (score > bestScore) { bestScore = score; best = info; }
        }

        if (best != null && bestScore >= 40) {
            try {
                // Ask Android for the package's real launcher entry point first.
                Intent launch = getPackageManager().getLaunchIntentForPackage(best.activityInfo.packageName);
                if (launch == null) {
                    launch = new Intent(Intent.ACTION_MAIN);
                    launch.addCategory(Intent.CATEGORY_LAUNCHER);
                    launch.setClassName(best.activityInfo.packageName, best.activityInfo.name);
                }
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(launch);
                String label = best.loadLabel(getPackageManager()).toString();
                String msg = label + " open ho gaya, Boss.";
                addMessage(msg,false); speak(msg);
                return true;
            } catch (Exception e) {
                return false;
            }
        }
        return false;
    }

    // Universal offline app launcher: searches apps visible in the Android launcher.
    private boolean handlePhoneCommand(String q) {
        String s = q.toLowerCase(Locale.ROOT).trim();

        if (hasAny(s,"time kya hai","what time is it","current time","kitne baje")) {
            String msg = "Abhi time " + new java.text.SimpleDateFormat("hh:mm a",Locale.getDefault()).format(new Date()) + " hai.";
            addMessage(msg,false); speak(msg); return true;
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
            String number = q.replaceAll("[^0-9+]", "");
            if (number.length() >= 8) {
                startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + number)));
                String msg = "Number dialer mein ready hai. Call karne se pehle check kar lena, Boss.";
                addMessage(msg,false); speak(msg);
            } else {
                String msg = "Boss, number ke saath bolo. Main dialer khol dunga.";
                addMessage(msg,false); speak(msg);
            }
            return true;
        }

        // Do not interpret ordinary conversation as an app name.
        boolean launchRequest = s.startsWith("open ") || s.startsWith("launch ")
            || s.startsWith("start ") || s.startsWith("khol") || s.startsWith("kholo")
            || s.startsWith("ओपन") || s.startsWith("खोल") || s.startsWith("चालू करो")
            || s.contains(" kholo") || s.contains(" khol") || s.contains(" खोल")
            || s.contains(" ओपन") || s.contains("chalu karo");
        if (!launchRequest) return false;

        String requested = cleanCommand(s);
        if (requested.isEmpty()) return false;
        if (launchInstalledApp(requested)) return true;

        // Common alternate names for apps whose launcher label differs from spoken name.
        if (requested.equals("maps") || requested.equals("google map")) {
            if (launchInstalledApp("Google Maps")) return true;
        }
        if (requested.equals("browser")) {
            if (launchInstalledApp("Chrome")) return true;
        }

        String msg = requested + " naam ka app installed apps mein nahi mila, Boss.";
        addMessage(msg,false); speak(msg);
        return true;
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
