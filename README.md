# Dark AI — Android APK Project

Ready-to-compile Capacitor Android project for **Dark AI**, bundled with the custom Dark AI particle-character launcher icons (`mipmap-*`), microphone permissions (`RECORD_AUDIO`), and a one-click GitHub Actions APK build workflow.

## Option 1: Build APK in the Cloud (No Android Studio Needed)
1. Unzip this folder and push it to a GitHub repository.
2. Open the **Actions** tab → **Build Dark AI Android APK** → **Run workflow**.
3. Download **DarkAI-debug-apk** (`app-debug.apk`) and install it on your Android phone.

## Option 2: Build APK Locally with Android Studio
```bash
npm install
npm run build
npx cap add android
cp -r android-icons/mipmap-* android/app/src/main/res/
npx cap open android
```
Then in Android Studio: **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
