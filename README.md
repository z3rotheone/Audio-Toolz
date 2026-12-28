# AVT

**Audio Video Toolz**

A simple Android app for everyday audio jobs, in dark gray and purple.

| Tool | What it does |
| --- | --- |
| **Trim** | Keep one part, or cut a part out. Fade in and out. |
| **Merge** | Join files back to back, with a crossfade, or with a gap. |
| **Split** | Cut at your own marks, into equal parts, by length, or at silences. |
| **Pitch** | Up or down an octave without changing the length. |
| **Speed** | 0.25x to 3x, with or without changing the pitch. |
| **Reverb** | Room, Studio, Hall and Cathedral, with sliders. |
| **Noise reduction** | Finds steady hiss and hum by itself, or learns it from a spot you pick. |
| **Video to audio** | Saves the sound from a video, converted or as an exact copy. |

Every tool plays a live preview before you save. Files save as MP3, M4A, WAV or FLAC to
`Music/AVT`, or to any folder you choose. Your original files are never changed, and
nothing you open leaves the phone.

## Install

Open the [latest release](../../releases/latest) on your phone, download **AVT.apk** and
open it. Needs Android 10 or newer. 

## Update

AVT checks this page for a newer version when you open it and shows an **Update** button on the
home screen. You can also tap **Check for updates** at the bottom. New versions install over the old
one and keep your settings.

## How it's built

Kotlin and Jetpack Compose. Every push to `main` builds the APK and publishes a release
(`.github/workflows/build.yml`).

- `dsp/`: the sound engine, plain Kotlin with no Android in it
- `media/`: opening, saving and live preview
- `ui/`: the screens
- `src/main/cpp/`: the LAME 3.100 MP3 encoder (LGPL, see `lame/COPYING`) and its bridge

Pushing to a `test/…` branch runs the app on an emulator and goes through every tool.
