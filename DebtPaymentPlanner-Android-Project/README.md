# Debt Payment Planner (Android Project)

Offline-ready Android WebView wrapper for **Debt Payment Planner**.

## Native Android integrations included
- **Local due-date notifications (`ReminderReceiver` + `AlarmManager`):** Schedules alerts **3 days before** and **on** each active debt's due date at 9:00 AM, automatically synced whenever debts are added, edited, or paid off. Requests `POST_NOTIFICATIONS` on Android 13+.
- **Keyboard & dark launch polish:** `windowSoftInputMode="adjustResize"` keeps form Save buttons above the keyboard, and matching light/dark `windowBackground` colors prevent white flashes on launch.
- **File import (`WebChromeClient.onShowFileChooser`):** **Import JSON** opens the native Android file picker.
- **JSON / CSV export (`AndroidBridge.shareFile` + `FileProvider`):** Opens the Android Share Sheet to save to Drive, Files, WhatsApp, or Email with zero storage permissions.
- **Native printing (`AndroidBridge.printPage` + `PrintManager`):** **Print plan** opens Android's print / Save-as-PDF preview.
- **Adaptive launcher icons:** Vector adaptive icons (`mipmap-anydpi-v26`) plus PNG fallbacks for API 24–25 (`mdpi`–`xxxhdpi`).
- **App name:** `Debt Payment Planner`.

## How to build the APK

### Option 1: GitHub Actions (No PC setup required)
1. Upload the contents of this folder to a new GitHub repository.
2. Open the **Actions** tab and run **Build Debug APK** (`.github/workflows/build-apk.yml`).
3. Download **DebtSavingsTracker-debug-apk** and install `app-debug.apk` on your Android phone.

### Option 2: Android Studio
1. Open this folder in Android Studio and wait for Gradle sync.
2. Click **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
3. Install `app/build/outputs/apk/debug/app-debug.apk`.
