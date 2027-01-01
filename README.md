# Orba — Native Android AI Speaking Partner (Zero-Server / BYOK)

Native Android (Kotlin + Jetpack Compose) English speaking partner inspired by Aloa:
- **Zero Backend / 100% Local Storage** with JSON Export & Restore
- **BYOK (Bring Your Own Key)**: Supports Google Gemini, Groq, OpenRouter, OpenAI-compatible endpoints, and custom Cloudflare Worker relays
- **4 Animated Orb Personas**: Default, Cute, Mean, Crazy
- **Guided Courses, Roleplay Scenarios, Tutor Feedback, Click-to-Save Vocab & Flashcards**
- **Automated APK Build** via GitHub Actions (`.github/workflows/build-apk.yml`)

## Quick Push via Termux
```bash
unzip Orba-Android-v1.0.0.zip -d Orba
cd Orba
git init
git branch -M main
git add .
git commit -m "Initial Orba v1.0.0"
git remote add origin https://github.com/YOUR_USERNAME/YOUR_REPO.git
git push -u origin main
```

Then open **GitHub -> Actions -> Build Orba Android APK -> Artifacts** and download `Orba-Debug-APK-v1.0.0`.
