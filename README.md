# WA Assistant

Kotlin / Jetpack Compose app: AI auto-replies to WhatsApp notifications and optional auto-answer for ordinary phone calls.

## Build the APK without Android Studio
1. Create a GitHub repository and push every file in this folder (keep the paths).
2. Open the repository's **Actions** tab. The "Build debug APK" workflow runs on every push (or use **Run workflow**).
3. When it finishes, open the run and download the **app-debug-apk** artifact. Unzip it and install `app-debug.apk`.

If `gradlew` or `gradle/wrapper/gradle-wrapper.jar` are missing, the workflow regenerates them automatically.

## First-time setup on the phone (Android 9+)
1. Open the app, tap **Open notification listener settings**, and enable *WA Assistant*.
2. Tap **Request permissions** and allow phone access.
3. Fill in API settings (an OpenRouter key works with the defaults) and tap **Save settings**.
4. Turn on **WhatsApp auto-reply** and/or **Auto-pick incoming calls**.
5. Exclude the app from battery optimization so Android doesn't stop the listener.

## Notes
- Group chats are skipped by default (`SKIP_GROUP_CHATS` in `WhatsAppReplyListenerService.kt`).
- WhatsApp calls are not handled; only standard phone calls are auto-answered.
- Calls are answered by `AutoPickCallService` (when this app is the default phone app) or by the phone-state fallback receiver (no default-app change needed).
- Making this app the default phone app removes your normal call screen. Leave it off unless you need it.
- Replies run through your chosen API provider, so message text leaves the device. Only enable it for chats where that is acceptable.
