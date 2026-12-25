# VoiceData Fake Audio Endpoint v0.1

A minimal Android proof-of-concept for three distinct tests:

1. **App-local virtual PCM endpoint** — a software queue that accepts and returns byte frames.
2. **Android audio output** — plays a short 1 kHz test tone using `AudioTrack`.
3. **Android microphone input** — records two seconds using `AudioRecord` after runtime permission.

## Critical limitation

The software endpoint is local to this app. It does **not** register a system-wide virtual microphone/speaker, replace Android's call audio route, or inject arbitrary bytes into a cellular modem/baseband. Ordinary third-party Android apps do not have a public API for those privileged operations.

The `AudioTrack` and `AudioRecord` tests use public Android APIs. They are not evidence that the SIM voice channel carries arbitrary digital payloads.

## Build

Open this folder in Android Studio, or build with a compatible Android SDK and Gradle installation:

```bash
gradle assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`

Minimum Android: API 26. Compile/target SDK: 35.

## Next experiment

Run test 1 first and record PASS/FAIL. Then run tests 2 and 3 on a physical phone. For a genuine OS-level virtual audio device, we would need a supported OEM/system integration or privileged audio HAL implementation; an ordinary APK cannot create that device by itself.
