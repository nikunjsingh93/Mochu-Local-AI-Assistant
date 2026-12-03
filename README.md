<p align="center">
  <img src="docs/assets/mochu-icon.svg" alt="Mochu AI logo" width="96" />
</p>

<h1 align="center">Mochu AI</h1>

<p align="center">
  A cute, private AI assistant that runs entirely on your Android phone. Chat, ask about documents and photos,
  create images, search the web, schedule tasks, talk with your voice, and build web, React and Python apps, all with on-device models.
</p>

<p align="center">
  <b>Runs fully on your phone. No sign-up, no cloud, works offline.</b>
</p>

## ✨ New in 2.0: Smart cards

Answers can now come with a card: a product with its price history, a stock, the day's headlines, a game score, a side-by-side comparison, a recipe checklist, a document summary or a place with its hours. The model only turns pages and documents it has read into the card, and every number on a card has to appear in its source, so cards never show a made-up price or score.

<table>
  <tr>
    <td align="center"><img src="docs/assets/cards/price.png" width="200" /><br/><sub>Price + history</sub></td>
    <td align="center"><img src="docs/assets/cards/stock.jpg" width="200" /><br/><sub>Stocks and crypto</sub></td>
    <td align="center"><img src="docs/assets/cards/compare.jpg" width="200" /><br/><sub>Product comparison</sub></td>
    <td align="center"><img src="docs/assets/cards/news.png" width="200" /><br/><sub>Headlines</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/assets/cards/recipe.jpg" width="200" /><br/><sub>Recipe checklist</sub></td>
    <td align="center"><img src="docs/assets/cards/document.jpg" width="200" /><br/><sub>Document summary</sub></td>
    <td align="center"><img src="docs/assets/cards/place.jpg" width="200" /><br/><sub>Places and hours</sub></td>
    <td></td>
  </tr>
</table>

Try: *"https://www.amazon.com/dp/… show its current price"*, *"what's the NVDA stock price today"*, *"compare [link] and [link]"*, *"give me a recipe for banana bread"*, *"is Costco open now in Toronto?"*, *"did the Leafs win their last game?"*, or attach a PDF. Scheduled tasks get cards too, so *"every day at 9am check the price of [link]"* builds a price-history chart over time.

## App Features

- **Smart cards** under answers: prices with history and the store's typical price, stocks and crypto, headlines, sports scores, product comparisons, recipes, document summaries with "ask more" buttons, and places with hours and Open in Maps
- **Chat** with on-device models: Gemma 4 E2B/E4B on the GPU, and GGUF models (Qwen3.5, including an MTP version that replies faster by checking its own guesses, Gemma 3 1B, LFM2.5, LFM3, Bonsai, Inkling 2 Mini, Ternary Bonsai 2.5 27B) on the CPU (or, experimentally, the GPU: OpenCL on Snapdragon, Vulkan on other phones), with visible thinking, a Quick / Balanced / Deep thinking button, a "Reading prompt n/total" counter, and model names marked GGUF or LiteRT
- **Downloads**: get models from the list or by searching Hugging Face; downloads left unfinished are listed under the models, to continue or delete
- **Models bigger than RAM (experimental)**: mixture-of-experts GGUF models stream the experts they need from storage; a 35B model (Ornith 1.5, IQ2) runs at about 7 tokens per second on a Galaxy S26 Ultra
- **Small models for budget phones**: phones with 6 GB of RAM or less get a 1B-class model recommended
- **Documents**: attach PDF, Word, text, CSV or code files and ask Mochu to summarize them or find things in them
- **Photos**: ask about pictures and screenshots (Gemma 4 and the GGUF models with photo support)
- **Image creation**: "draw a cozy cabin at sunset" makes an image on the phone (SD-Turbo, SDXS, DreamShaper), with size, aspect ratio and steps settings
- **Web search and an in-app Browser**: Mochu searches when a question needs current info and cites its sources; open any page and tap **Ask about this page**
- **Memory**: "remember that…" facts used in every chat, managed in Settings
- **Tasks**: scheduled assistant tasks ("every day at 11pm give me the latest tech news") with notifications, plus timers, a stopwatch and reminders
- **Voice**: talk with the mic; replies can be read aloud. Mochu can be your phone's **default digital assistant**: hold the side button or use the assistant gesture to start a voice chat
- **Code**: build web apps, React + TypeScript apps and Python programs in projects with several chats, run them right away (preview, console, Python terminal), and export as an Android APK, a Capacitor project or a ZIP
- **Local API server**: let other devices on your Wi-Fi use the phone's model through an OpenAI-compatible API, including **tool calling** (OpenAI `tools` / `tool_calls`, streamed or not) for agents and apps that run their own functions
- **Home server models**: save multiple OpenAI-compatible APIs in Models, then connect to a saved API and choose a model. Works with Ollama, LM Studio, llama.cpp, vLLM and Unsloth.
- **Combine devices (experimental)**: run a GGUF model too big for one device across your phones and tablets on the same Wi-Fi. Pair with a 4-digit code; Mochu splits the model by free memory, keeps going if a device briefly drops out, and the local API server can serve the combined model to your laptop. All devices need the same Mochu version
- **Themes**: System, Light, Dark or pure **AMOLED black**, with seven colors or your wallpaper colors, remembered on each device
- Everything runs on the phone by default; chats, files and models stay on the device

## Screenshots

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/01-home.png" width="200" /><br/><sub>Welcome screen</sub></td>
    <td align="center"><img src="docs/screenshots/02-docs.png" width="200" /><br/><sub>Ask about documents</sub></td>
    <td align="center"><img src="docs/screenshots/05-image.png" width="200" /><br/><sub>Images made on the phone</sub></td>
    <td align="center"><img src="docs/screenshots/06-memory.png" width="200" /><br/><sub>Memory</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/07-browser.png" width="200" /><br/><sub>In-app Browser</sub></td>
    <td align="center"><img src="docs/screenshots/08-ask.png" width="200" /><br/><sub>Ask about this page</sub></td>
    <td align="center"><img src="docs/screenshots/03-task.png" width="200" /><br/><sub>Schedule a task from chat</sub></td>
    <td align="center"><img src="docs/screenshots/04-tasks.jpg" width="200" /><br/><sub>Tasks</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/10-code-writing.png" width="200" /><br/><sub>Code writing a React app</sub></td>
    <td align="center"><img src="docs/screenshots/09-react.png" width="200" /><br/><sub>React app running in Code</sub></td>
    <td align="center"><img src="docs/screenshots/11-python.png" width="200" /><br/><sub>Python in the terminal</sub></td>
    <td></td>
  </tr>
</table>

## Device Requirements

Minimum (app + basic usage):
- Android 12 or newer
- 6 GB RAM
- 4 GB free storage for app, workspace, and model files

Recommended (comfortable local model experience):
- Android 13 or newer
- 8 GB RAM or more
- Mid-range to flagship processor
- 4-6 GB free storage (depending on model size and project assets)

Notes:
- Larger `.litertlm` models need more RAM and storage.
- First model load can take longer; later runs are usually faster.

## Installing

1. Go to the GitHub **Releases** page: [latest release](https://github.com/nikunjsingh93/Mochu-Local-AI-Assistant/releases/latest)
2. Download the latest APK from the most recent release.
3. Open the APK on your Android device and install it.
4. Launch **Mochu AI**.

Upgrading from v1.0.6 or earlier: v1.0.7 and later are signed with a new key, so they install as a separate app next to the old one. Export any projects you want to keep from the old app (Files → Save ZIP), then uninstall it.

## Using the App

1. Open Mochu AI and download a model from the **Models** tab (the app recommends one for your phone), or import a `.litertlm` / `.gguf` file.
2. Chat with Mochu, or switch to **Code** to build a web, React or Python app from a prompt.
3. Use the globe for web search, **+** for photos and documents, the bulb for thinking, the mic to talk, and the clock for tasks and reminders.

## Security and Privacy Notes

- Generated project files stay inside app-private storage by default.
- External web navigation is restricted in preview flow.
- Imported files/models are handled locally on-device.

## Development

### Tech Stack

- Kotlin
- Jetpack Compose (Material 3)
- Android WebView
- LiteRT-LM Android runtime (`.litertlm` models, CPU/GPU/NPU)
- llama.cpp via JNI (`.gguf` models: CPU, optional OpenCL or Vulkan GPU; Hexagon NPU in local builds, see `.ai/PROJECT.md`)
- ML Kit (OCR / labeling helpers)

### Requirements

- Android Studio (recent stable)
- JDK 17+
- Android SDK matching project config
- Android NDK 28.2 and CMake 3.31.6 (install from Android Studio's SDK Manager)
- Optional, for the Vulkan GPU option on Windows: Visual Studio Build Tools with C++, and build with `tools\gradle-vulkan.bat`
- The llama.cpp, stable-diffusion.cpp, Vulkan-Headers and SPIRV-Headers submodules: clone with `git clone --recurse-submodules`, or run `git submodule update --init` in an existing checkout

### Project Structure

- `app/src/main/java/com/nikunj/gemmabuilder/` - main app source
- `app/src/main/res/` - Android resources
- `app/src/main/AndroidManifest.xml` - app manifest
- `app/build.gradle.kts` - app module build config

### Build Notes

Current app version:

- `versionName`: `2.5.0`
- `applicationId`: `com.nikunj.mochu`

LiteRT-LM dependency is pinned in app Gradle config. If your environment needs it, you can switch to `latest.release`.

### Signing Release Builds

Release builds are signed when `keystore.properties` exists at the project root (it is gitignored). Copy `keystore.properties.example`, point `storeFile` at your keystore, and fill in the passwords. Without it, `assembleRelease` produces an unsigned APK. Keep the keystore and its password backed up outside the repo: every future update must be signed with the same key.

## License

This project is licensed under the MIT License. See [LICENSE](LICENSE) for details.
