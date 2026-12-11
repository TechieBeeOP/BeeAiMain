<p align="center">
  <img src="logo.png" alt="Bee AI Logo" width="280"/>
</p>

<h1 align="center">Bee AI</h1>

<p align="center">
  <strong>Your AI Companion. One Intelligent Experience.</strong>
</p>

<p align="center">
  A modern native Android AI companion featuring a premium frosted-glass interface, user-configured AI provider APIs, local chat history, and voice dictation.
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Android-green?style=flat-square&logo=android"/>
  <img src="https://img.shields.io/badge/Language-Kotlin-purple?style=flat-square&logo=kotlin"/>
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-blue?style=flat-square"/>
  <img src="https://img.shields.io/badge/Min%20SDK-24-orange?style=flat-square"/>
  <img src="https://img.shields.io/badge/Target%20SDK-36-blue?style=flat-square"/>
</p>

---

## ✨ Features

- 🧊 **Frosted Glass UI:** A modern translucent interface with a premium glass-inspired design.
- 🤖 **AI Companion:** AI conversations through Gemini, OpenAI, Anthropic, OpenRouter, or a custom OpenAI-compatible endpoint.
- ⚔️ **Bring Your Own API Key:** Configure a provider, model name, API key, and custom base URL.
- 🔑 **Bring Your Own Key:** Add an API key for Gemini, OpenAI, Claude, OpenRouter or any OpenAI-compatible server and chat with it directly.
- 💬 **Local Chat History:** Keep your conversations stored locally.
- 🎙️ **Voice Dictation:** Interact with AI using voice input.
- 📱 **Native Android Experience:** Built with Kotlin and Jetpack Compose.
- ⚡ **Modern Architecture:** Powered by Android Jetpack libraries.

---

## 📸 Screenshots

<p align="center">
  <img src="screenshot.png" alt="Bee AI App Screenshot" width="100%"/>
</p>

---

## 🚀 Installation

1. Visit the [Releases](https://github.com/TechieBeeOP/Bee-Ai/releases) page.
2. Download the latest available APK.
3. Install the APK on your Android device.
4. Allow installation from unknown sources if requested.
5. Open Bee AI and start exploring.

---

## 🛠️ Build from Source

### Requirements

- Android Studio (latest stable version)
- JDK 17
- Android SDK 36
- Gradle (managed by the wrapper)

### Steps

**1. Clone the repository**

```bash
git clone https://github.com/TechieBeeOP/Bee-Ai.git
cd Bee-Ai
```

**2. Open the project**

Open the project in Android Studio and allow Gradle to sync. No `.env` file or build-time API key is needed.

**3. Build and run**

Select the `app` configuration and run the project on an Android emulator or physical Android device.

---

## 🔑 Use your own AI API key

To chat, open **Settings → Add your AI API key**, choose a provider, enter its model name and API key, then save. For a custom OpenAI-compatible server, also enter its base URL.

1. Pick a provider: Google Gemini, OpenAI, Anthropic Claude, OpenRouter, or Custom.
2. Type the model name (for example `gemini-2.5-flash`, `gpt-4o-mini`, `claude-sonnet-4-5`).
3. Paste your API key. For Custom, also set the base URL of your OpenAI-compatible server.
4. Tap **Save key**. The model appears in the model list and your prompts go straight to that provider.

The key is stored in the app's private preferences on the phone only. It is never written to the repository. Requests are sent to the provider configured in the app. Direct API mode currently supports text prompts.

---

---

## 🔐 Security

- Never commit API keys or private credentials to the repository.
- API keys added in the app stay on the device, in private app storage.
- Store build and signing credentials in GitHub Secrets.
- Never expose signing keys or passwords publicly.
## 👨‍💻 Developer

**Developed by TechieBeeOP**

- GitHub: [@TechieBeeOP](https://github.com/TechieBeeOP)
- Repository: [Bee AI](https://github.com/TechieBeeOP/Bee-Ai)

---

## 📄 License

No license has been specified yet.
