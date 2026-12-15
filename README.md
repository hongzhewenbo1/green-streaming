# Green Streaming – Ambient-Light-Aware Adaptive Video Streaming

Android video player that adapts **bitrate and video brightness to the ambient light** measured by the phone's light sensor, with the goal of reducing energy consumption during MPEG-DASH streaming.

Project for the course *Advanced Web Technologies* (TU Berlin, summer semester 2024).

## How it works

```
 input video ──► video_processing.sh ──► 5 bitrates × 5 brightness levels ──► DASH manifest (.mpd)
                 (ffmpeg + MP4Box)                                                  │
                                                                                     ▼  HTTP
 Android light sensor (lux) ──► brightness level ──► ExoPlayer track selection ──► playback
```

**Server side** (`server/`)
- `video_processing.sh` encodes a video at 250k–1500k bitrates and creates darker/brighter variants of each (`ffmpeg`, `eq=brightness`), then packages everything as an MPEG-DASH stream with `MP4Box`.
- An nginx Docker container serves the DASH files.

**Client side** (`android-app/`, Kotlin, AndroidX Media3 / ExoPlayer)
- Reads ambient light (lux) from the phone's light sensor.
- Maps the lux value to a brightness level and overrides ExoPlayer's track selection so it plays the matching representation (darker video in dark rooms).
- Modes for comparison: adaptive (light-aware), always-lowest and always-highest bitrate.
- Logs bitrate, stall time, CPU usage and ambient light to a CSV file for evaluation.

## Run it

**1. Prepare a stream** (requires `ffmpeg` and `MP4Box`/GPAC)

```bash
cd server
./video_processing.sh -i my_video.mp4 -o www/videos
docker compose up --build        # serves the files via nginx
```

**2. Build the app** (Android Studio or command line, JDK 17+)

```bash
cd android-app
./gradlew assembleDebug          # APK: app/build/outputs/apk/debug/app-debug.apk
```

Set the manifest URL of your server in `MainActivity.kt` (buttons on the start screen), install the APK on a phone with a light sensor and start playback.

## Status

- Build: `./gradlew assembleDebug testDebugUnitTest` passes (checked December 2026).
- `video_processing.sh` was re-tested with a generated test clip: it produces 55 MP4 files and a DASH manifest with 25 representations.
- Prototype: the server URL is hard-coded and there is no automated end-to-end test.

## My role

The project started as a team of two. After my teammate left the course, I completed the project on my own, including the final Kotlin player, the light-aware track selection and the evaluation logging. Jorinde Wellmer was part of the team in the early phase (up to the mid-term presentation).

## Tech

Kotlin · Android · AndroidX Media3 (ExoPlayer) · MPEG-DASH · ffmpeg · MP4Box · nginx · Docker · Bash
