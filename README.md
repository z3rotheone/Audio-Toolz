<img src="app/src/main/res/drawable-nodpi/avt_logo.webp" width="140" alt="AVT">

# AVT

**Audio Video Toolz**

A simple Android app for everyday audio, video and photo jobs, in black and white. The home screen has
three buttons: **Audio**, **Video** and **Pics**.

## Audio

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

Every tool plays a live preview before you save. Files save as MP3, M4A, WAV or FLAC.

## Video

The picture is on top, the tools are in a row under it, and the timeline runs along the bottom.
**Swipe** the timeline to move through the video and **pinch** it to zoom in, down to single frames,
for exact cuts. It snaps to the cuts between clips. Every tool works on the clip under the line in the
middle, and what you trim off stays in sight, darkened, so you can pull it back in.

- **Split** and **Trim:** cut at the line, or drag the white ends of a clip, which snap to it
- **Crop:** drag the corners, or pick 1:1, 4:5, 9:16, 16:9, 3:4 or 4:3
- **Text:** type straight onto the picture, then set the size, angle, color, font and timing
- **Music** and **Volume:** add a song or voiceover, mute the video or just one clip
- **Speed:** 0.25x to 4x, and voices keep their pitch
- **Filter**, **Adjust** and **Fade:** one-tap looks, brightness, contrast, color, warmth, fades
- **Canvas:** 16:9, 9:16, 1:1, 4:5 or 4:3, fit or fill, zoom and move
- **Rotate**, **Flip**, **Copy**, **Delete** and reorder clips, and join videos and photos
- **Undo and redo** for everything, and a full screen preview

When you save, **10 MB** and **100 MB** pick the best resolution, FPS and quality that stay under that
size, and check the finished file to be sure. **Unlimited** goes for the best quality. You can also
set the resolution, FPS and quality yourself.

## Pics

**Crop**, **rotate** and **flip** a picture, put **text** on it at any angle, and use the same **filters** and
adjustments as the video editor. Saves as JPG or PNG, full size or smaller.

## Saving and sharing

Audio saves to `Music/AVT`, video to `Movies/AVT` and pictures to `Pictures/AVT`, or everything goes
to one folder you choose under **Saved files**. When a file is done you can send it straight to a
**text message** or **Discord**. Your original files are never changed, and nothing you open leaves
the phone unless you share it.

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
- `media/`: opening, saving and live preview of audio
- `video/`: the video editor, using Google's Media3 to preview and export
- `pics/`: the photo editor
- `ui/`: the screens
- `src/main/cpp/`: the LAME 3.100 MP3 encoder (LGPL, see `lame/COPYING`) and its bridge

Pushing to a `test/…` branch runs the app on an emulator and goes through every tool.
