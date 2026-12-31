# PocketMind

An Android AI agent that runs its model on the phone. It answers questions, sets alarms and timers, handles your notes and messages, and with a larger model does tasks inside other apps. After you download a model once, it works with no internet.

> [!WARNING]
> **This is an early version that nobody has tried on a real phone yet.** It has only passed automated tests and runs on a computer.
>
> **Guardrails are off by default.** Until you turn them on in Settings, PocketMind can pay, send, delete and change settings without asking you first. Small models make mistakes, so turn guardrails on before you give it Screen control.

## Install

1. Download the APK from [Releases](https://github.com/YousefAshraf4/PocketMind/releases) and open it on the phone. Allow installs from that app if Android asks.
2. Open PocketMind and download the model it recommends for your phone, or choose another. Wi-Fi is best.
3. In PocketMind's settings, turn on Guardrails. Then turn on Screen control and Messages if you want them. If Android says a setting is restricted, open App info, tap the three dots, then Allow restricted settings.
4. Long-press the home screen to add the Ask and Notes widgets. Add the "Ask about this screen" tile from Quick Settings.

Needs Android 9 or newer, a 64-bit phone and at least 3 GB of memory. If you have a copy of 0.1.0 from before it was published here, uninstall it first, because it was signed with a different key.

PocketMind isn't on Google Play. Play's [accessibility policy](https://support.google.com/googleplay/android-developer/answer/10964491) doesn't allow apps that plan and carry out actions in other apps by themselves.

## Privacy

The model runs on the phone. The app uses the internet only to download models from Hugging Face. What it reads on your screen and in your notifications stays on the phone. When it does a task in another app, that app can still go online as usual.

## What is where

| Path | What it holds |
| --- | --- |
| `core/` | The agent, tools, guardrail rules and model recommendations. Plain Kotlin, tested without a phone. |
| `app/` | The Android app: screens, widgets, screen control, notifications, downloads. |
| `app/.../engine/LiteRtEngine.kt` | Runs the model with Google's LiteRT-LM. |
| `modelcheck/` | Runs the same agent and engine with a real model on a computer. |

## How it works

- **Chat** (`Agent.kt`): the model answers or asks for a tool, the app runs the tool, and the result goes back to the model.
- **Tasks in other apps** (`ScreenAgent.kt`): the app reads the screen as text, the model picks one step, the app does it and reads the screen again. Only the Gemma models do this.
- **Small models** get a short list of fitting tools for each message and show a tool's result as the answer. The word lists behind that are in English. Other languages get every tool, which is less reliable.
- **Guardrails** (`Guardrails.kt`): off by default. When on, the app checks the button and screen text itself before each step and asks the user about payments, sending, deleting and account changes. It stops at sign-in screens. The word lists cover English, Arabic, Spanish, French and German. In other phone languages it asks before every tap. Word rules can miss an unusual button.
- **In both modes** the user checks reply drafts, does verification codes, fingerprints and CAPTCHAs, and the agent never works PocketMind's own screens.

## Change the models

Edit `ModelCatalog` in `core/.../Models.kt`. Each entry has a pinned version, exact size and checksum. The phone rules are in `recommend()` in the same file.

## Build and test

Needs JDK 21 and the Android SDK (platform 37.1).

    ./gradlew :app:assembleDebug                        # APK in app/build/outputs/apk/debug
    ./gradlew :core:test :app:testDebugUnitTest         # tests, and screenshots in app/build/screens
    ./gradlew :modelcheck:installDist                   # then, with Java 25:
    modelcheck/build/install/modelcheck/bin/modelcheck gemma-4-e2b path/to/gemma-4-E2B-it.litertlm

To sign a release, put your key in the project folder with a `keystore.properties` file beside it, then run `./gradlew :app:assembleRelease`. Git ignores both files. Without them, the release APK is unsigned.

    storeFile=my-release.jks
    storePassword=...
    keyAlias=...
    keyPassword=...

## Licence

PocketMind is under the [Apache License 2.0](LICENSE). The parts it includes and their licences are in [`licenses/`](licenses/COMPONENTS.txt). When you update a dependency, update that folder too.

The AI models are separate downloads with their own licences. Gemma 4 is Apache 2.0. LFM2.5 is under the LFM Open License 1.0, which limits commercial use by larger companies.
