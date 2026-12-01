package com.ultron.assistant;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.icu.text.Transliterator;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.ContactsContract;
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
    private static final int CONTACTS_PERMISSION = 43;
    private static final int CALL_PERMISSION = 44;
    private String pendingContactQuery = "";
    private String pendingCallNumber = "";
    private Button wakeButton;
    private static final int WAKE_PERMISSION = 45;

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("ultron", MODE_PRIVATE);
        buildUi();
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) tts.setLanguage(new Locale("hi", "IN"));
        });
        addMessage("ULTRON ready, Boss! Main apps khol sakta hoon aur basic phone commands samajh sakta hoon. AI chat ke liye abhi API key chahiye.", false);
        updateWakeButton();
        handleWakeIntent(getIntent());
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
        wakeButton = styledButton("START HEY ULTRON", false);
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(-2, -2);
        wp.setMargins(0, dp(8), 0, 0);
        reactorArea.addView(wakeButton, wp);
        wakeButton.setOnClickListener(v -> toggleWakeService());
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

    private void updateWakeButton() {
        if (wakeButton == null || prefs == null) return;
        boolean active = prefs.getBoolean("wake_service_active", false);
        wakeButton.setText(active ? "STOP HEY ULTRON" : "START HEY ULTRON");
        wakeButton.setTextColor(active ? 0xffffffff : 0xffffb3b3);
    }

    private void toggleWakeService() {
        if (prefs.getBoolean("wake_service_active", false)) {
            stopService(new Intent(this, WakeWordService.class));
            prefs.edit().putBoolean("wake_service_active", false).apply();
            updateWakeButton();
            String msg = "Wake word listening band kar di, Boss.";
            addMessage(msg, false); speak(msg);
            return;
        }
        requestWakePermissionsAndStart();
    }

    private void requestWakePermissionsAndStart() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, WAKE_PERMISSION);
            return;
        }
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, WAKE_PERMISSION);
            return;
        }
        startWakeWordForegroundService();
    }

    private void startWakeWordForegroundService() {
        try {
            Intent service = new Intent(this, WakeWordService.class);
            service.setAction(WakeWordService.ACTION_START);
            if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(service);
            else startService(service);
            prefs.edit().putBoolean("wake_service_active", true).apply();
            updateWakeButton();
            String msg = "Hey ULTRON listening start ho gaya. Notification check karo, Boss.";
            addMessage(msg, false); speak(msg);
        } catch (Exception e) {
            prefs.edit().putBoolean("wake_service_active", false).apply();
            updateWakeButton();
            String msg = "Hands-free service start nahi hua: " + e.getMessage();
            addMessage(msg, false); speak(msg);
        }
    }

    private void handleWakeIntent(Intent intent) {
        if (intent == null || !intent.getBooleanExtra("wake_notification", false)) return;
        String command = intent.getStringExtra("wake_command");
        if (command != null && !command.trim().isEmpty()) {
            input.setText(command);
            send();
        } else {
            listen();
        }
        intent.removeExtra("wake_notification");
        intent.removeExtra("wake_command");
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleWakeIntent(intent);
    }

    @Override protected void onResume() {
        super.onResume();
        updateWakeButton();
    }

    private TextView addMessage(String s, boolean user) {
        TextView v = text((user ? "YOU  /  " : "ULTRON  /  ") + s,14);
        v.setTextColor(user ? 0xffffdddd : 0xffe8f5ff);
        v.setBackground(shape(user ? 0xff3a1010 : 0xff1d0b0b,
                user ? 0xff9f2020 : 0xff5c1010, 1, 18));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                user ? (int)(getResources().getDisplayMetrics().widthPixels * .84f) : -1,-2);
        p.gravity = user ? Gravity.RIGHT : Gravity.LEFT;
        p.setMargins(0,dp(5),0,dp(5)); messages.addView(v,p);
        return v;
    }

    private void speak(String s) {
        if (tts != null) tts.speak(s, TextToSpeech.QUEUE_FLUSH, null, "ultron_reply");
    }

    private boolean hasAny(String s, String... words) {
        for (String w : words) if (s.contains(w)) return true;
        return false;
    }

    // Normalize spoken Hindi, Hinglish and English commands into a simple app/action name.
    private String cleanCommand(String q) {
        String s = q == null ? "" : q.toLowerCase(Locale.ROOT).trim();
        s = s.replaceAll("[,!?।]+", " ");
        String[] remove = {
            "please", "जरा", "प्लीज", "कृपया", "मेरे लिए",
            "खोलकर", "खोल दो", "खोलो", "खोलना", "खोलिए", "खोल", "ओपन करो", "ओपन",
            "चालू कर दो", "चालू करो", "चालू कर", "चलाओ", "चलाइए", "शुरू करो",
            "open", "launch", "start", "khol do", "kholo", "khol", "chalu karo", "chalu kar",
            "app", "application", "को", "मेरा", "मेरी", "मेरे"
        };
        for (String word : remove) s = s.replace(word, " ");
        s = s.replaceAll("[^\\p{L}\\p{N}]+", " ").trim().replaceAll("\\s+", " ");
        String compact = s.replace(" ", "");

        // Frequent Hindi speech-recognition variants for common app names.
        if (hasAny(compact, "व्हाट्सएप", "व्हाट्सऐप", "वाट्सएप", "व्हाटसएप", "वहटसएप")) return "whatsapp";
        if (hasAny(compact, "यूट्यूब", "युट्यूब", "युटुब", "यूटुब", "यूटूब")) return "youtube";
        if (hasAny(compact, "इंस्टाग्राम", "इंस्टाग्रैम")) return "instagram";
        if (hasAny(compact, "फेसबुक")) return "facebook";
        if (hasAny(compact, "क्रोम", "गूगलक्रोम", "करोम", "करम", "कुरोम", "क्रोम")) return "chrome";
        if (hasAny(compact, "गूगलमैप्स", "गूगलमैप", "मैप", "नक्शा")) return "maps";
        if (hasAny(compact, "टेलीग्राम")) return "telegram";
        if (hasAny(compact, "जीमेल", "गूगलमेल")) return "gmail";
        if (hasAny(compact, "फोन", "डायलर")) return "phone";
        if (hasAny(compact, "कैमरा")) return "camera";
        if (hasAny(compact, "सेटिंग", "सेटिंग्स")) return "settings";
        return s;
    }

    // Convert Hindi speech text to a comparable Latin sound form.
    private String phoneticKey(String value) {
        String s = value == null ? "" : value.toLowerCase(Locale.ROOT).trim();
        try {
            s = Transliterator.getInstance("Devanagari-Latin; Latin-ASCII").transliterate(s);
        } catch (Exception ignored) { }
        s = s.replaceAll("[^a-z0-9]", "");
        // Hindi transliteration often writes the English F sound as "ph" (फ).
        s = s.replace("ph", "f");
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
        String wanted = cleanCommand(requestedName);
        String wantedCompact = wanted.replaceAll("\\s+", "");
        String wantedSound = phoneticKey(wantedCompact);
        if (wantedCompact.isEmpty()) return false;

        PackageManager pm = getPackageManager();
        List<android.content.pm.ApplicationInfo> installed =
                pm.getInstalledApplications(PackageManager.MATCH_ALL);
        android.content.pm.ApplicationInfo best = null;
        int bestScore = 0;
        int secondScore = 0;

        for (android.content.pm.ApplicationInfo app : installed) {
            if (app.packageName.equals(getPackageName())) continue;
            Intent launch = pm.getLaunchIntentForPackage(app.packageName);
            if (launch == null) continue;

            String label = pm.getApplicationLabel(app).toString();
            String labelNorm = cleanCommand(label);
            String packageNorm = cleanCommand(app.packageName.replace('.', ' '));
            String labelCompact = labelNorm.replaceAll("\\s+", "");
            String packageCompact = packageNorm.replaceAll("\\s+", "");
            int score = 0;

            // Exact app label/package matches are safest and always take priority.
            if (labelCompact.equals(wantedCompact)) score = 150;
            else if (packageCompact.equals(wantedCompact)) score = 140;

            // Phonetic fallback compares the COMPLETE requested name with the COMPLETE
            // app label only. Never match one short syllable against an unrelated app token.
            String labelSound = phoneticKey(label);
            String packageSound = phoneticKey(app.packageName.replace('.', ' '));

            // Multi-word matching: every spoken word must match a DIFFERENT word
            // in the installed app label. This handles Hindi transliteration such
            // as "फ्री फायर" -> "free fire", including labels like "Garena Free Fire MAX".
            if (score == 0) {
                String[] wantedParts = wanted.split("\\s+");
                String[] labelParts = label.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+");
                boolean[] used = new boolean[labelParts.length];
                int matched = 0;
                int required = 0;
                for (String part : wantedParts) {
                    String sound = phoneticKey(part);
                    if (sound.length() < 2) continue;
                    required++;
                    for (int k = 0; k < labelParts.length; k++) {
                        if (used[k]) continue;
                        String candidateSound = phoneticKey(labelParts[k]);
                        if (candidateSound.length() >= 2
                                && editDistance(sound, candidateSound) <= 1) {
                            used[k] = true;
                            matched++;
                            break;
                        }
                    }
                }
                if (required >= 2 && matched == required) score = 130;
            }

            if (score == 0 && !wantedSound.isEmpty()) {
                if (labelSound.equals(wantedSound) || packageSound.equals(wantedSound)) {
                    score = 120;
                } else {
                    int labelDistance = editDistance(wantedSound, labelSound);
                    int packageDistance = editDistance(wantedSound, packageSound);
                    boolean closeLabel = labelDistance == 1
                            && Math.abs(wantedSound.length() - labelSound.length()) <= 1;
                    boolean closePackage = packageDistance == 1
                            && Math.abs(wantedSound.length() - packageSound.length()) <= 1;
                    // Allow only a tiny transcription variation for a full app name.
                    if (wantedSound.length() >= 4 && (closeLabel || closePackage)) score = 85;
                }
            }

            if (score > bestScore) {
                secondScore = bestScore;
                bestScore = score;
                best = app;
            } else if (score > secondScore) {
                secondScore = score;
            }
        }

        // If there is no confident match, do not launch a random unrelated app.
        if (best != null && bestScore >= 85 && (bestScore >= 120 || bestScore - secondScore >= 15)) {
            try {
                Intent launch = pm.getLaunchIntentForPackage(best.packageName);
                if (launch == null) return false;
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(launch);
                String label = pm.getApplicationLabel(best).toString();
                String msg = label + " open ho gaya, Boss.";
                addMessage(msg, false);
                speak(msg);
                return true;
            } catch (Exception e) {
                return false;
            }
        }
        return false;
    }

    private String extractContactName(String command) {
        String s = command == null ? "" : command.toLowerCase(Locale.ROOT).trim();
        s = s.replaceAll("[,!?।]+", " ");
        String[] remove = {"मुझे", "मुझको", "जरा", "प्लीज", "कृपया", "इसको", "इसे",
            "को कॉल लगा दो", "को कॉल लगाओ", "को कॉल लगाना", "को कॉल करो",
            "को फोन लगा दो", "को फोन लगाओ", "को फोन करो", "को कॉल", "को फोन",
            "कॉल लगा दो", "कॉल लगाओ", "कॉल लगाना", "कॉल करो", "कॉल लगा",
            "फोन लगा दो", "फोन लगाओ", "फोन करो", "फोन लगा", "call", "phone",
            "lagao", "laga do", "laga", "karo", "kar do", "ko", "please", "isko", "ise", "kisko"};
        for (String word : remove) s = s.replace(word, " ");
        return s.replaceAll("[^\\p{L}\\p{N}]+", " ").trim().replaceAll("\\s+", " ");
    }

    private void startContactCall(String spoken) {
        String name = extractContactName(spoken);
        if (name.isEmpty()) {
            String msg = "Kis contact ko call karna hai, Boss? Naam bolo.";
            addMessage(msg, false); speak(msg); return;
        }
        pendingContactQuery = name;
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, CONTACTS_PERMISSION);
            return;
        }
        searchContactNumbers(name);
    }

    private String normalizePhoneNumber(String number) {
        if (number == null) return "";
        String digits = number.replaceAll("[^0-9]", "");
        // Treat country-code-prefixed and local versions of the same Indian number as identical.
        if (digits.length() > 10 && digits.endsWith(digits.substring(digits.length() - 10))) {
            digits = digits.substring(digits.length() - 10);
        }
        return digits;
    }

    private void searchContactNumbers(String name) {
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<String> numbers = new ArrayList<>();
        String wanted = name.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
        Cursor cursor = null;
        ArrayList<String> exactLabels = new ArrayList<>();
        ArrayList<String> exactNumbers = new ArrayList<>();
        ArrayList<String> partialLabels = new ArrayList<>();
        ArrayList<String> partialNumbers = new ArrayList<>();
        HashSet<String> exactSeen = new HashSet<>();
        HashSet<String> partialSeen = new HashSet<>();
        try {
            cursor = getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER},
                null, null, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " COLLATE NOCASE ASC");
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    String contactName = cursor.getString(0);
                    String number = cursor.getString(1);
                    if (contactName == null || number == null || number.trim().isEmpty()) continue;
                    String normalizedName = contactName.toLowerCase(Locale.ROOT)
                        .replaceAll("[^\\p{L}\\p{N}]", "");
                    String normalizedNumber = normalizePhoneNumber(number);
                    if (normalizedNumber.isEmpty()) continue;
                    String display = contactName + "  •  " + number;
                    if (normalizedName.equals(wanted)) {
                        if (exactSeen.add(normalizedNumber)) {
                            exactLabels.add(display);
                            exactNumbers.add(number);
                        }
                    } else if (normalizedName.contains(wanted) || wanted.contains(normalizedName)) {
                        if (partialSeen.add(normalizedNumber)) {
                            partialLabels.add(display);
                            partialNumbers.add(number);
                        }
                    }
                }
            }
        } catch (Exception e) {
            String msg = "Contacts access nahi ho paya, Boss.";
            addMessage(msg, false); speak(msg); return;
        } finally {
            if (cursor != null) cursor.close();
        }
        // Exact full-name matches take priority over partial-name matches.
        if (!exactNumbers.isEmpty()) {
            labels.addAll(exactLabels);
            numbers.addAll(exactNumbers);
        } else {
            labels.addAll(partialLabels);
            numbers.addAll(partialNumbers);
        }
        if (numbers.isEmpty()) {
            String msg = name + " naam ka contact nahi mila, Boss.";
            addMessage(msg, false); speak(msg); return;
        }
        if (numbers.size() == 1) {
            pendingCallNumber = numbers.get(0);
            if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.CALL_PHONE}, CALL_PERMISSION);
            } else {
                placeCall(pendingCallNumber);
            }
            return;
        }
        new android.app.AlertDialog.Builder(this).setTitle("Kaun sa contact?")
            .setItems(labels.toArray(new String[0]), (dialog, which) ->
                confirmCall(labels.get(which), numbers.get(which)))
            .setNegativeButton("CANCEL", null).show();
    }

    private void confirmCall(String label, String number) {
        new android.app.AlertDialog.Builder(this)
            .setTitle("ULTRON call confirmation")
            .setMessage(label + "\\nKya main is contact ko call karun?")
            .setNegativeButton("CANCEL", (d, w) -> {
                String msg = "Theek hai Boss, call cancel kar diya.";
                addMessage(msg, false); speak(msg);
            })
            .setPositiveButton("CALL", (d, w) -> {
                pendingCallNumber = number;
                if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{Manifest.permission.CALL_PHONE}, CALL_PERMISSION);
                } else {
                    placeCall(number);
                }
            }).show();
    }

    private void placeCall(String number) {
        try {
            Intent call = new Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(number)));
            startActivity(call);
            String msg = "Calling " + number + ", Boss.";
            addMessage(msg, false); speak(msg);
        } catch (SecurityException e) {
            String msg = "Call permission nahi mili, Boss.";
            addMessage(msg, false); speak(msg);
        } catch (Exception e) {
            String msg = "Call nahi lag paya, Boss.";
            addMessage(msg, false); speak(msg);
        }
        pendingCallNumber = "";
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == WAKE_PERMISSION) {
            boolean audioAllowed = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
            if (!audioAllowed) {
                updateWakeButton();
                String msg = "Wake word ke liye microphone permission zaroori hai, Boss.";
                addMessage(msg, false); speak(msg);
                return;
            }
            if (android.os.Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, WAKE_PERMISSION);
                return;
            }
            if (!prefs.getBoolean("wake_service_active", false)) startWakeWordForegroundService();
            else updateWakeButton();
            return;
        }
        if (grantResults.length == 0 || grantResults[0] != PackageManager.PERMISSION_GRANTED) {
            String msg = "Permission nahi mili, Boss. Settings mein permission allow karna.";
            addMessage(msg, false); speak(msg); return;
        }
        if (requestCode == CONTACTS_PERMISSION) {
            searchContactNumbers(pendingContactQuery);
        } else if (requestCode == CALL_PERMISSION && !pendingCallNumber.isEmpty()) {
            placeCall(pendingCallNumber);
        }
    }

    // Universal offline app launcher: searches apps visible in the Android launcher.
    // Offline phone commands in Hindi, Hinglish and English.
    private boolean handlePhoneCommand(String q) {
        String s = q == null ? "" : q.toLowerCase(Locale.ROOT).trim();

        if (hasAny(s, "समय क्या है", "समय बताओ", "अभी कितने बजे", "कितने बजे हैं",
                "टाइम क्या है", "टाइम क्या हुआ", "अभी टाइम", "टाइम बताओ",
                "time kya hai", "time kya hua", "abhi time kya", "kya time hua",
                "kitna time hua", "time batao", "samay batao",
                "what time is it", "what's the time", "what is the time",
                "tell me the time", "current time", "time now", "kitne baje")) {
            String msg = "अभी समय " + new java.text.SimpleDateFormat("hh:mm a", Locale.getDefault()).format(new Date()) + " है, Boss.";
            addMessage(msg, false); speak(msg); return true;
        }

        if (hasAny(s, "कैमरा खोल", "कैमरा ओपन", "camera kholo", "open camera")) {
            try { startActivity(new Intent(MediaStore.ACTION_IMAGE_CAPTURE)); }
            catch (Exception e) { addMessage("कैमरा नहीं खुल पाया, Boss.", false); }
            return true;
        }
        if (hasAny(s, "सेटिंग खोल", "सेटिंग्स खोल", "सेटिंग ओपन", "settings kholo", "open settings")) {
            try { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
            catch (Exception e) { addMessage("सेटिंग्स नहीं खुल पाईं, Boss.", false); }
            return true;
        }
        if (hasAny(s, "फोन खोल", "डायलर खोल", "कॉल करने", "phone kholo", "dialer kholo", "open phone", "open dialer")) {
            try { startActivity(new Intent(Intent.ACTION_DIAL)); }
            catch (Exception e) { addMessage("फोन डायलर नहीं खुल पाया, Boss.", false); }
            return true;
        }

        if (hasAny(s, "कॉल", "call", "फोन लगा", "फोन लगाओ", "फोन करो",
                "call lagao", "call karo", "phone lagao", "phone karo")) {
            startContactCall(s);
            return true;
        }

        boolean launchRequest = hasAny(s,
            "open", "launch", "start", "khol", "kholo", "खोल", "ओपन", "चालू कर", "चलाओ", "शुरू करो");
        if (!launchRequest) return false;

        String requested = cleanCommand(s);
        if (requested.isEmpty()) return false;
        if (launchInstalledApp(requested)) return true;

        if (requested.equals("maps") && launchInstalledApp("Google Maps")) return true;
        if (requested.equals("browser") && launchInstalledApp("Chrome")) return true;

        String msg = requested + " नाम का ऐप फोन में नहीं मिला, Boss.";
        addMessage(msg, false); speak(msg);
        return true;
    }

    private void listen() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},7); return;
        }
        try {
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            // Let Android recognize both Hindi commands and English app names in one sentence.
            // Language switching is supported by Android 14+ speech recognizers; older
            // recognizers simply ignore these optional extras.
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                i.putExtra("android.speech.extra.ENABLE_LANGUAGE_SWITCH", "balanced");
                ArrayList<String> langs = new ArrayList<>();
                langs.add("hi-IN");
                langs.add("en-IN");
                i.putStringArrayListExtra("android.speech.extra.LANGUAGE_SWITCH_ALLOWED_LANGUAGES", langs);
            } else {
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN");
            }
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5);
            startActivityForResult(i,SPEECH);
        } catch (Exception e) { addMessage("Voice recognition is not available on this phone.",false); }
    }

    @Override protected void onActivityResult(int r,int c,Intent d) {
        super.onActivityResult(r,c,d);
        if (r == SPEECH && c == RESULT_OK && d != null) {
            ArrayList<String> a = d.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (a != null && !a.isEmpty()) {
                // Prefer an alternate transcript that clearly contains a phone/app command.
                String chosen = a.get(0);
                for (String candidate : a) {
                    String lower = candidate.toLowerCase(Locale.ROOT);
                    if (hasAny(lower, "खोल", "ओपन", "चालू कर", "चलाओ", "शुरू करो",
                            "open", "launch", "start", "khol", "kholo")) {
                        chosen = candidate;
                        break;
                    }
                }
                input.setText(chosen);
                send();
            }
        }
    }

    private void send() {
        String q = input.getText().toString().trim();
        if (q.isEmpty()) return;
        input.setText(""); addMessage(q,true);
        if (handlePhoneCommand(q)) return;

        String key = prefs.getString("key","");
        String model = prefs.getString("model","gemini-flash-latest");
        if (model == null || model.trim().isEmpty() || model.startsWith("gpt-")) model = "gemini-flash-latest";
        final String selectedModel = model;
        if (key.isEmpty()) {
            String msg = "Phone command samajh nahi aaya. App kholne ke liye bolo: YouTube kholo, WhatsApp kholo, Camera kholo, Settings kholo. AI chat ke liye AI SETTINGS mein API key chahiye.";
            addMessage(msg,false); speak(msg); return;
        }
        TextView thinkingView = addMessage("Thinking...",false);
        worker.execute(() -> {
            String answer = "";
            try {
                JSONObject body = new JSONObject();
                JSONObject system = new JSONObject();
                system.put("parts", new JSONArray().put(new JSONObject().put("text",
                    "You are ULTRON, a helpful Hindi and English voice assistant. Be concise and respectful.")));
                body.put("systemInstruction", system);
                JSONArray contents = new JSONArray();
                contents.put(new JSONObject().put("role","user")
                    .put("parts", new JSONArray().put(new JSONObject().put("text",q))));
                body.put("contents", contents);

                // Try the user's selected model first, then Google's rolling Flash alias,
                // then the known current Flash model. Retry temporary capacity errors.
                LinkedHashSet<String> modelChoices = new LinkedHashSet<>();
                modelChoices.add(selectedModel);
                modelChoices.add("gemini-3.8-flash");
                modelChoices.add("gemini-3.5-flash-lite");
                Exception lastError = null;
                boolean completed = false;
                // Try each model once and immediately move to the next fallback.
                for (String candidateModel : modelChoices) {
                    try {
                        answer = requestGemini(candidateModel, key, body);
                        completed = true;
                        break;
                    } catch (Exception e) {
                        lastError = e;
                        String detail = e.getMessage() == null ? "" : e.getMessage().toLowerCase(Locale.ROOT);
                        boolean temporary = detail.contains("http 429") || detail.contains("http 500")
                            || detail.contains("http 502") || detail.contains("http 503")
                            || detail.contains("http 504") || detail.contains("high demand")
                            || detail.contains("overloaded") || detail.contains("resource_exhausted")
                            || detail.contains("temporarily unavailable") || detail.contains("timeout") || detail.contains("timed out");
                        boolean missingModel = detail.contains("http 404") || detail.contains("model not found");
                        if (!temporary && !missingModel) throw e;
                    }
                }
                if (!completed) {
                    String detail = lastError == null ? "Unknown Gemini error" : lastError.getMessage();
                    throw new Exception("Gemini busy/unavailable on backup models. " + detail);
                }
            } catch (Exception e) {
                String detail = e.getMessage() == null ? "Unknown error" : e.getMessage();
                if (detail.toLowerCase(Locale.ROOT).contains("high demand")
                        || detail.toLowerCase(Locale.ROOT).contains("overloaded")
                        || detail.toLowerCase(Locale.ROOT).contains("resource_exhausted")
                        || detail.contains("HTTP 429") || detail.contains("HTTP 503")) {
                    answer = "Gemini ke servers abhi busy hain, Boss. ULTRON ne retry aur backup models try kiye. Thodi der baad dobara try karein.";
                } else {
                    answer = "Connection/API error: " + detail;
                }
            }
            final String reply = answer;
            runOnUiThread(() -> { thinkingView.setText("ULTRON  /  " + reply); speak(reply); });
        });
    }

    private String requestGemini(String model, String key, JSONObject body) throws Exception {
        HttpURLConnection con = null;
        try {
            String apiUrl = "https://generativelanguage.googleapis.com/v1beta/models/"
                + model + ":generateContent";
            con = (HttpURLConnection)new URL(apiUrl).openConnection();
            con.setRequestMethod("POST");
            con.setConnectTimeout(20000);
            con.setReadTimeout(45000);
            con.setDoOutput(true);
            con.setRequestProperty("Content-Type","application/json");
            con.setRequestProperty("x-goog-api-key",key);
            try (OutputStream os = con.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = con.getResponseCode();
            InputStream is = code < 400 ? con.getInputStream() : con.getErrorStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int count;
            while ((count = is.read(buffer)) != -1) out.write(buffer,0,count);
            JSONObject res = new JSONObject(out.toString("UTF-8"));
            if (code >= 400) {
                JSONObject err = res.optJSONObject("error");
                String message = err != null ? err.optString("message",res.toString()) : res.toString();
                throw new Exception("HTTP " + code + ": " + message);
            }
            JSONArray candidates = res.optJSONArray("candidates");
            if (candidates == null || candidates.length() == 0) {
                throw new Exception("Gemini returned no answer: " + res.toString());
            }
            JSONObject content = candidates.getJSONObject(0).optJSONObject("content");
            JSONArray parts = content == null ? null : content.optJSONArray("parts");
            StringBuilder replyText = new StringBuilder();
            if (parts != null) {
                for (int i = 0; i < parts.length(); i++) {
                    String partText = parts.getJSONObject(i).optString("text","");
                    if (!partText.isEmpty()) {
                        if (replyText.length() > 0) replyText.append("\\n");
                        replyText.append(partText);
                    }
                }
            }
            return replyText.length() > 0 ? replyText.toString()
                : "Gemini se text reply nahi mila, Boss.";
        } finally {
            if (con != null) con.disconnect();
        }
    }

    private void showSettings() {
        LinearLayout box = new LinearLayout(this); box.setOrientation(1); box.setPadding(20,10,20,10);
        EditText key = new EditText(this); key.setSingleLine(); key.setHint("Gemini API key");
        key.setInputType(129); key.setText(prefs.getString("key","")); box.addView(key);
        EditText model = new EditText(this); model.setSingleLine(); model.setHint("Gemini model");
        String savedModel = prefs.getString("model","gemini-flash-latest");
        if (savedModel == null || savedModel.trim().isEmpty() || savedModel.startsWith("gpt-")) savedModel = "gemini-flash-latest";
        model.setText(savedModel); box.addView(model);
        new android.app.AlertDialog.Builder(this).setTitle("ULTRON GEMINI SETTINGS")
            .setMessage("Google Gemini API • Default: gemini-flash-latest • Automatic retry + backup model enabled").setView(box)
            .setNegativeButton("CANCEL",null)
            .setPositiveButton("SAVE",(d,w)->{
                prefs.edit().putString("key",key.getText().toString().trim())
                    .putString("model",model.getText().toString().trim()).apply();
                Toast.makeText(this,"Settings saved",Toast.LENGTH_SHORT).show();
            }).show();
    }

    @Override protected void onDestroy() {
        if (tts != null) tts.shutdown(); worker.shutdown(); super.onDestroy();
    }
}
