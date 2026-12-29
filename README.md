# MHAJ AI (مھاج) v0.6

**Created by Muhammad Hassan**

## Important (why old APK looked unchanged)

Old `build.yml` was unzipping an **old MHAJ-AI.zip** and overwriting the new source.
That workflow and zip are **deleted**. Only `android.yml` remains — it builds the live source tree.

## v0.6 changes

- **VoiceEngine**: Google TTS engine, pitch ~1.18 (young medium boy voice), rate 0.95
- Better Urdu locale selection (ur-PK → ur-IN fallback)
- Text cleanup so code/markdown is not mangled when spoken
- Darker neon theme colors
- Fast / Smart / Build modes
- Phone + app control
- Speak when spoken / type when typed + speaker buttons
- No image/video/audio generation

## Voice quality tip (required for good Urdu)

On the phone:

1. **Settings → Accessibility → Text-to-speech output**
2. Preferred engine: **Speech Recognition & Synthesis (Google)**
3. Install **Urdu** voice data (offline pack)
4. Optional: set language to Urdu (Pakistan / India)

Without Urdu voice data, Android falls back to English pronunciation of Urdu words.

## Build

GitHub Actions → workflow **Android APK** → artifact `MHAJ-AI-debug`

```bash
gradle assembleDebug
```
