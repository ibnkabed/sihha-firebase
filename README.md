# Sihha — your lab results, explained on your phone

**Demo video:** https://youtu.be/sEvQlU1go7s · **APK:** https://github.com/ibnkabed/sihha-firebase/releases/tag/v1.0

Sihha (Arabic for *health*) keeps your lab results, medications and supplements on your Android phone, flags values outside your own lab's range, charts how each test moves over time, and prepares a summary for your next doctor visit. It does not diagnose or recommend treatment.

Built for **#BuildHybridAI 2026** with the **Firebase AI Logic hybrid inference SDK**: health data is personal, so every AI request is sent to **Gemini Nano on the phone first** and only falls back to **Gemini in the cloud** when the phone has no on-device model.

## Sections

Home (at a glance) · Results · **Data** — steps, sleep, heart rate, resting heart rate, exercise, blood oxygen and breathing from **Android Health Connect** (any watch or phone app that writes to it), with week and 30-day views, or an imported file · Meds and supplements · More: reports and the doctor brief, coming-up tests and follow-ups, medical profile, about.

## What the AI does

| Feature | Input | Output | Where it runs |
| --- | --- | --- | --- |
| **Scan a lab report** | One photo (Bitmap) + instruction | Structured JSON: test, value, unit, range, date — reviewed by you before saving | On-device (text + image, JSON schema), cloud fallback |
| **Explain this result** | One test's history | 4–6 plain sentences: what it measures, where the latest value sits, how it moved, what to ask the doctor | On-device, cloud fallback |
| **Brief for my doctor** | The app's own rule-based summary | Three short parts: what changed, questions to ask, current medications | On-device, cloud fallback |

Every answer shows its source on screen: **On-device · Gemini Nano** or **Cloud · Gemini** (read from `response.inferenceSource`).

## How Firebase is used

- **Firebase AI Logic** (`firebase-ai` 18.2.0 + `firebase-ai-ondevice` 16.0.0-beta08): `generativeModel(modelName, onDeviceConfig = OnDeviceConfig(InferenceMode.PREFER_ON_DEVICE))`, structured output with `Schema` for report scanning. See [`AiFactory.kt`](app/src/contest/java/com/ibnkabed/health/AiFactory.kt).
- **On-device model lifecycle**: `FirebaseAIOnDevice.checkStatus()` at start; if the model is downloadable it is downloaded early, so the first request can stay on the phone. The About screen shows the live status.
- **App Check**: enforced for AI Logic; the debug provider is installed for the contest build.
- **Remote Config**: `cloud_model` and `inference_mode` can switch the cloud model or the hybrid mode without a new release.

## Build

Requirements: JDK 17, Android SDK 36.

1. Create a Firebase project, enable **AI Logic** (Gemini Developer API), and register an Android app with package `com.ibnkabed.health.hybrid`.
2. Create `firebase.properties` in the project root (it is git-ignored):
   ```properties
   apiKey=...
   appId=...
   projectId=...
   senderId=...
   ```
3. `./gradlew assembleDebug` (or `gradle assembleDebug`), install, and register the App Check debug token printed in logcat in the Firebase console.

On-device inference needs a phone supported by the ML Kit Prompt API (Gemini Nano). Everywhere else the app answers from the cloud through the same code path.

## Privacy

Records are stored only in the app's private storage on the phone; export and import are manual JSON files. On-device AI requests never leave the phone. Cloud requests send only the text or photo needed for that one answer.

## License

MIT — Copyright (c) 2026 IbnKabed. See [LICENSE](LICENSE).
