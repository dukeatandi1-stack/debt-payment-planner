package ke.local.debttracker;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.AlarmManager;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.view.WindowInsetsControllerCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {
    private static final String PREFS_NAME = "debt_planner_alarms";
    private static final String KEY_ALARM_COUNT = "alarm_count";

    private WebView webView;
    private ValueCallback<Uri[]> filePathCallback;

    private final ActivityResultLauncher<Intent> fileChooserLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (filePathCallback == null) return;
                Uri[] results = null;
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    Uri dataUri = result.getData().getData();
                    if (dataUri != null) {
                        results = new Uri[]{dataUri};
                    }
                }
                filePathCallback.onReceiveValue(results);
                filePathCallback = null;
            });

    private final ActivityResultLauncher<String> notificationPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), ignored -> {
                // No action needed; reminders display automatically when granted
            });

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        ReminderReceiver.ensureChannel(this, nm);
        requestNotificationPermissionIfNeeded();

        webView = new WebView(this);
        updateSystemBarAndBackground();
        setContentView(webView);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true);
        settings.setSupportZoom(false);

        webView.addJavascriptInterface(new AndroidBridge(), "AndroidBridge");
        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(
                    WebView view,
                    ValueCallback<Uri[]> callback,
                    FileChooserParams params
            ) {
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);
                }
                filePathCallback = callback;
                try {
                    Intent intent = params.createIntent();
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    fileChooserLauncher.launch(intent);
                    return true;
                } catch (Exception e) {
                    filePathCallback = null;
                    Toast.makeText(MainActivity.this, "No file picker available.", Toast.LENGTH_SHORT).show();
                    return false;
                }
            }
        });

        webView.loadUrl("file:///android_asset/index.html");

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack();
                } else {
                    finish();
                }
            }
        });
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        updateSystemBarAndBackground();
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
            }
        }
    }

    private void updateSystemBarAndBackground() {
        int nightMode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        boolean isNight = nightMode == Configuration.UI_MODE_NIGHT_YES;
        WindowInsetsControllerCompat controller =
                new WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(false);
        controller.setAppearanceLightNavigationBars(!isNight);
        if (webView != null) {
            webView.setBackgroundColor(Color.parseColor(isNight ? "#0e1513" : "#edf2f0"));
        }
    }

    private void scheduleDebtReminders(String jsonPayload) {
        AlarmManager alarmManager = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) return;

        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        int oldCount = prefs.getInt(KEY_ALARM_COUNT, 0);
        for (int i = 0; i < oldCount; i++) {
            Intent cancelIntent = new Intent(this, ReminderReceiver.class);
            PendingIntent pi = PendingIntent.getBroadcast(
                    this,
                    2000 + i,
                    cancelIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );
            alarmManager.cancel(pi);
        }

        int scheduled = 0;
        long now = System.currentTimeMillis();
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.US);

        try {
            JSONArray items = new JSONArray(jsonPayload != null ? jsonPayload : "[]");
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.getJSONObject(i);
                String name = item.optString("name", "Debt");
                String dueDate = item.optString("dueDate", "");
                String amountLabel = item.optString("amount", "");
                if (dueDate.isEmpty()) continue;

                Date parsed = sdf.parse(dueDate);
                if (parsed == null) continue;

                // Schedule 3 days before due date (9:00 AM) and on the due date (9:00 AM)
                int[] offsets = new int[]{-3, 0};
                for (int offset : offsets) {
                    Calendar cal = Calendar.getInstance();
                    cal.setTime(parsed);
                    cal.add(Calendar.DAY_OF_YEAR, offset);
                    cal.set(Calendar.HOUR_OF_DAY, 9);
                    cal.set(Calendar.MINUTE, 0);
                    cal.set(Calendar.SECOND, 0);
                    cal.set(Calendar.MILLISECOND, 0);

                    long triggerAt = cal.getTimeInMillis();
                    if (triggerAt <= now + 60_000L) continue;

                    String title = offset == 0
                            ? name + " is due today"
                            : name + " is due in 3 days";
                    String body = amountLabel.isEmpty()
                            ? "Due date: " + dueDate + ". Open Debt Payment Planner to record your payment."
                            : "Remaining: " + amountLabel + " (due " + dueDate + "). Open Debt Payment Planner to log your payment.";

                    int reqCode = 2000 + scheduled;
                    Intent intent = new Intent(this, ReminderReceiver.class);
                    intent.putExtra(ReminderReceiver.EXTRA_TITLE, title);
                    intent.putExtra(ReminderReceiver.EXTRA_BODY, body);
                    intent.putExtra(ReminderReceiver.EXTRA_ID, reqCode);

                    PendingIntent pi = PendingIntent.getBroadcast(
                            this,
                            reqCode,
                            intent,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                    );
                    alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAt, pi);
                    scheduled++;
                }
            }
        } catch (Exception ignored) {
            // Keep existing app running cleanly if payload parsing fails
        }

        prefs.edit().putInt(KEY_ALARM_COUNT, scheduled).apply();
    }

    private class AndroidBridge {
        @JavascriptInterface
        public void shareFile(String filename, String mimeType, String content) {
            runOnUiThread(() -> {
                try {
                    String safeName = (filename == null || filename.trim().isEmpty())
                            ? "debt-planner-export.txt"
                            : filename.replaceAll("[^a-zA-Z0-9._-]", "_");
                    File exportDir = new File(getCacheDir(), "exports");
                    if (!exportDir.exists() && !exportDir.mkdirs()) {
                        Toast.makeText(MainActivity.this, "Could not create export folder.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    File outFile = new File(exportDir, safeName);
                    try (FileOutputStream fos = new FileOutputStream(outFile)) {
                        fos.write((content != null ? content : "").getBytes(StandardCharsets.UTF_8));
                    }

                    Uri uri = FileProvider.getUriForFile(
                            MainActivity.this,
                            getPackageName() + ".fileprovider",
                            outFile
                    );
                    Intent shareIntent = new Intent(Intent.ACTION_SEND);
                    shareIntent.setType(mimeType != null && !mimeType.isEmpty() ? mimeType : "text/plain");
                    shareIntent.putExtra(Intent.EXTRA_STREAM, uri);
                    shareIntent.putExtra(Intent.EXTRA_SUBJECT, safeName);
                    shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(shareIntent, "Save or share " + safeName));
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "Export failed. Use Copy text instead.", Toast.LENGTH_SHORT).show();
                }
            });
        }

        @JavascriptInterface
        public void printPage() {
            runOnUiThread(() -> {
                try {
                    PrintManager printManager = (PrintManager) getSystemService(Context.PRINT_SERVICE);
                    if (printManager == null || webView == null) {
                        Toast.makeText(MainActivity.this, "Printing is unavailable on this device.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String jobName = "Debt Payment Plan";
                    PrintDocumentAdapter adapter = webView.createPrintDocumentAdapter(jobName);
                    printManager.print(jobName, adapter, new PrintAttributes.Builder().build());
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "Could not open print preview.", Toast.LENGTH_SHORT).show();
                }
            });
        }

        @JavascriptInterface
        public void syncReminders(String jsonPayload) {
            runOnUiThread(() -> scheduleDebtReminders(jsonPayload));
        }
    }

    @Override
    protected void onDestroy() {
        if (filePathCallback != null) {
            filePathCallback.onReceiveValue(null);
            filePathCallback = null;
        }
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }
}
