# MHAJ AI (مھاج) v0.5

**Created by Muhammad Hassan**

Personal multi-AI Android assistant focused on:

- Natural chat (Urdu / English / Roman Urdu)
- **Strong coding** (Build mode)
- **Phone & app control**
- Voice conversation with correct speak/type rules

---

## What this version does

| Feature | Status |
|---------|--------|
| Multi-AI providers (Gemini, OpenAI, Claude, Grok, DeepSeek, Mistral, Qwen, Custom) | ✅ |
| Automatic model discovery & selection | ✅ |
| **Fast / Smart / Build modes** | ✅ |
| Speak → reply spoken · Type → reply typed | ✅ |
| Speaker button on every AI message | ✅ |
| Wake-word style hands-free (“مھاج”) | ✅ |
| Phone controller (apps, torch, volume, alarm, dial, SMS, Wi-Fi, Bluetooth, battery…) | ✅ |
| App launcher / list apps | ✅ |
| Personal memory | ✅ |
| Encrypted API keys (Android Keystore) | ✅ |
| Identity: Muhammad Hassan / مھاج | ✅ |
| Image / Video / Audio generation | ❌ Removed (as requested) |

---

## Modes

- **Smart** — balanced default
- **Fast** — prefers lighter / faster models
- **Build** — prefers strongest coding models (Claude / GPT / DeepSeek first)

---

## Voice rules (important)

1. When you **speak**, MHAJ **speaks** the answer (and shows it in chat).
2. When you **type**, MHAJ **types** the answer only.
3. Every AI message has a **Speaker** button → play / stop that message.
4. Hands-free: tap the orb or mic → say **“مھاج”** → it replies “جی، میں حاضر ہوں۔”

---

## Phone control

MHAJ can (with your permissions):

- Open installed apps (WhatsApp, Chrome, YouTube, Camera, Settings…)
- List apps by name
- Flashlight on/off
- Volume up/down
- Set alarm
- Battery status
- Open dialer / SMS composer
- Wi-Fi / Bluetooth / main Settings
- Open URLs

These work especially well with **Gemini** (function calling).

---

## Setup

1. Open **Settings** tab
2. Paste API key for at least one provider → **Save** → **Test**
3. (Optional) Choose **Build** mode for coding work
4. Grant microphone permission when asked

---

## Build APK

GitHub Actions builds a debug APK on every push to `main`.

Or locally:

```bash
gradle assembleDebug
```

APK path: `app/build/outputs/apk/debug/app-debug.apk`

---

## Identity

MHAJ permanently knows:

> مجھے محمد حسن نے بنایا ہے۔ میں ان کا ذاتی AI اسسٹنٹ مھاج ہوں۔

---

## Notes

- No image, video or audio generation in this version.
- Background continuous wake-word while screen-off is limited by Android; hands-free works while the app is open / recent.
- Prefer a secure backend proxy for production API keys (keys in an APK can be extracted).
