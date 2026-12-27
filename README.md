# J.A.R.V.I.S

A personal AI assistant for the Samsung Galaxy Watch Ultra, with a companion app on a Galaxy S26 Ultra.

- **wear/**: the watch app (Wear OS, Compose for Wear OS). Tap "Fråga", speak, and get a short Swedish answer on screen and read aloud.
- **mobile/**: the phone app. Holds your Claude API key (encrypted with the Android Keystore), receives questions from the watch and asks Claude.
- **core/**: message format shared by the watch and phone. The Claude client lives in `mobile/` so the watch app stays small.

Plan and architecture: see the project doc "J.A.R.V.I.S watch assistant: architecture and plan".

## Status

| Phase | What | State |
| --- | --- | --- |
| 1 | Ask a question from the watch | Builds; not yet tested on devices |
| 2 | Reminders: say "påminn mig…", alert on phone and watch, list on both | Builds; not yet tested on devices |
| 3 | Conversation transcription synced to the phone | Not started |
| Email | Say "mejla Anna att…", check the draft, then "Skicka" | Builds; not yet tested on devices or with a real mail server |
| Wake word | Say "Okay Jarvis" instead of tapping | Builds; matches openWakeWord's reference output; not yet tested on devices |
| 4 | Polish (tile, search, settings) | Not started |

## Screenshots

Rendered from the real UI code with Robolectric (`./gradlew :wear:testDebugUnitTest :mobile:testDebugUnitTest -Proborazzi.record=true`).

| Watch | | Phone |
| --- | --- | --- |
| ![Home](wear/screenshots/watch-1-home.png) | ![Answer](wear/screenshots/watch-3-answer.png) | ![Phone](mobile/screenshots/phone-1-home.png) |
| ![Email](wear/screenshots/watch-5-email.png) | ![Send](wear/screenshots/watch-5b-email-send.png) | ![Email settings](mobile/screenshots/phone-2-email.png) |
| ![Thinking](wear/screenshots/watch-2-listening.png) | ![Reminders](wear/screenshots/watch-4-reminders.png) | |

## How it works

1. The watch uses its built-in speech recognition (Swedish, `sv-SE`) to turn your question into text.
2. It sends the text to the phone over the Wearable Data Layer (`/jarvis/ask`).
3. The phone calls the Claude API (`claude-opus-5-5`, low effort, short Swedish answers) and keeps the conversation for 5 minutes so follow-up questions work.
4. The answer goes back to the watch (`/jarvis/answer`), is shown, and is read aloud with the watch's Swedish voice if installed.

**Reminders:** say for example "påminn mig i morgon kl. 9 att ringa tandläkaren". Claude calls a `create_reminder` tool, the phone stores it and sets an exact alarm, and the notification (with a "Klar" button) is mirrored to the watch. Claude can also list and cancel reminders. The watch's "Påminnelser" screen shows upcoming ones, synced from the phone.

**Email:** say for example "mejla Anna att jag blir tio minuter sen". Claude looks up the address and writes the email, and the watch shows the recipient, address and text with "Skicka", "Ändra" and "Avbryt". Press "Skicka", or say "Okay Jarvis" and then "ja, skicka". Nothing is ever sent in the same turn as it was written; `EmailDesk` in `core/` enforces that, not the prompt. Set the sending account in the phone app under "Mejl"; the sign-in is tested before it is saved. Any provider that allows SMTP with a password or app password works (Outlook.com and Hotmail do not). Addresses come from emails you have sent before and, if you allow it, the phone's contacts. Some providers do not put emails sent this way in your "Skickat" folder.

**Wake word:** turn on "Okay Jarvis" on the watch's home screen. A microphone foreground service runs openWakeWord's models on the watch (LiteRT, ~3.7 MB of models in `wear/src/main/assets/wakeword/`). When it hears the phrase, the watch buzzes, listens for your question, asks the phone, reads the answer aloud and shows it as a notification, then listens again. Android only lets it start while the app is open, so after restarting the watch open J.A.R.V.I.S once. It uses the "hey jarvis" model, which in tests with synthetic voices fires just as strongly on "okay jarvis"; real voices and accents still need testing. Adjust `WakeWordService.THRESHOLD` if it triggers by mistake or misses you. The model is CC BY-NC-SA 4.0 (personal use only).

**Without the phone:** if the phone is out of reach and a Claude API key is saved on the watch, the watch asks Claude itself over Wi-Fi. It answers questions and can send email, but cannot make reminders (they live on the phone). Save the key from the computer, with the watch connected over adb:

```
adb shell am broadcast -n se.jarvis.assistant/se.jarvis.wear.ApiKeyReceiver -a se.jarvis.SET_API_KEY --es key sk-ant-DIN-NYCKEL
```

The answer should say `data="API-nyckeln är sparad på klockan."`. Send it without `--es key ...` to remove the key. Only adb can send this (the receiver requires the `DUMP` permission). The key is stored encrypted with the Android Keystore.

To send email without the phone, save the account on the watch the same way (one line; leave out `server` and `port` for Gmail, iCloud and Yahoo). The answer says whether the sign-in worked. Send it without `--es address ...` to remove the account.

```
adb shell am broadcast -n se.jarvis.assistant/se.jarvis.wear.EmailAccountReceiver -a se.jarvis.SET_EMAIL --es address DIN-ADRESS --es password DITT-LÖSENORD --es server SMTP-SERVER --ei port 465 --es name DITT-NAMN
```

If Claude declines a question, the request falls back to another model automatically (server-side fallbacks).

## Build and install (Windows)

1. Install [Android Studio](https://developer.android.com/studio) and open this folder. Let Gradle sync; accept any suggested version updates.
2. **Phone:** enable Developer options and USB or wireless debugging. Run the `mobile` configuration.
3. **Watch:** Settings > About watch > Software > tap "Software version" 5 times to enable Developer options. Then Developer options > ADB debugging and Wireless debugging. Pair it from Android Studio (Device Manager > Pair devices using Wi-Fi). Run the `wear` configuration.
4. Open J.A.R.V.I.S on the phone, paste your Claude API key from the [Claude Console](https://console.anthropic.com), and tap "Spara nyckel". Try "Testa en fråga".
5. Open J.A.R.V.I.S on the watch and tap "Fråga".

Both apps must be built from the same computer (same debug signing key) and share the application ID `se.jarvis.assistant`, or the watch cannot find the phone.

## Try it without the devices (emulators)

1. In Android Studio, open **Device Manager** and create a **phone** (e.g. Pixel 9) with a system image that has **Google Play**.
2. Create a **Wear OS** device: *Wear OS Large Round*, newest Wear OS image.
3. Start both. In Device Manager, open the phone's menu > **Pair Wearable**, pick the watch and follow the steps (it installs the Wear OS app on the phone emulator).
4. Run the `mobile` configuration on the phone emulator, enter your API key, then run `wear` on the watch emulator.
5. Microphone: in each emulator open **Extended controls (…) > Microphone** and turn on **Virtual microphone uses host audio input**. Allow microphone access for Android Studio in Windows privacy settings.

Works in emulators: asking questions, Claude's answers, reminders and their notifications. May not: Swedish speech recognition and the Swedish voice (emulator images often lack them; type a question on the phone instead), and battery use of the wake word.

## Requirements

- JDK 17+, Android Gradle Plugin 9.5.3, Gradle 9.6 (wrapper included), compile SDK 37.2.
- Phone: Android 12+. Watch: Wear OS 5+.
