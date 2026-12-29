# PocketMind

An Android AI agent that runs its model on the phone. After a model is downloaded once, it works with no internet.

## Install

1. Copy `PocketMind-0.1.0.apk` to the phone and open it. Allow installs from that app if Android asks.
2. Open PocketMind and download the recommended model. Wi-Fi is best.
3. In PocketMind's settings, turn on Screen control and Messages if you want them. If Android says a setting is restricted, open App info, tap the three dots, then Allow restricted settings.
4. Long-press the home screen to add the Ask and Notes widgets. Add the "Ask about this screen" tile from Quick Settings.

Needs Android 9 or newer, a 64-bit phone and at least 3 GB of memory.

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

    ./gradlew :app:assembleRelease                      # APK in app/build/outputs/apk/release
    ./gradlew :core:test :app:testDebugUnitTest         # tests, and screenshots in app/build/screens
    ./gradlew :modelcheck:installDist                   # then, with Java 25:
    modelcheck/build/install/modelcheck/bin/modelcheck gemma-4-e2b path/to/gemma-4-E2B-it.litertlm

## Licences

Figtree font: OFL (`licenses/Figtree-OFL.txt`). LiteRT-LM and Gemma 4: Apache 2.0. LFM2.5: LFM Open License 1.0, which limits commercial use by larger companies.
