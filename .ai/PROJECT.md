# Project Knowledge

## Overview

**Mochu AI** is a private AI assistant for Android that runs models entirely on the phone. It has no account, no cloud and works offline. It's open source (MIT) at https://github.com/nikunjsingh93/Mochu-Local-AI-Assistant, and the APKs are published as GitHub releases.

Main features:
- **Chat** with on-device models, with visible thinking.
- **Documents and photos:** ask about attached files and pictures.
- **Image creation** on the phone.
- **Web search** and an in-app **Browser**.
- **Memory:** facts the user asks Mochu to remember.
- **Scheduled assistant tasks**, reminders, timers and a stopwatch.
- **Voice** input and read-aloud replies. Mochu can be the phone's **default digital assistant** (2.4.1): the side button or assistant gesture opens a voice chat.
- **Code:** build web, React and Python apps and export them as APKs.
- **Local API server** (OpenAI-compatible) for other devices on the same Wi-Fi, with **tool calling** (2.3.0).
- **Home-server models** from Ollama, LM Studio and similar, with multiple saved OpenAI-compatible APIs.
- **Smart cards** under answers (new in 2.0).
- **Combine devices** (experimental, 2.1): one GGUF model split across several phones and tablets with llama.cpp RPC.
- **Hugging Face search** (2.2.0): find and download any GGUF from the Models tab.

## Technology Stack

- **App:** Kotlin and Jetpack Compose (Material 3) in a single app module. compileSdk/targetSdk 36, minSdk 31 (Android 12+).
- **Package:** `com.nikunj.mochu`. The Kotlin source package is still `com.nikunj.gemmabuilder`, from the project's original name.
- **LiteRT models** (`.litertlm`, e.g. Gemma 4 E2B/E4B) run on the GPU through `com.google.ai.edge.litertlm:litertlm-android` (pinned version in `app/build.gradle.kts`).
- **GGUF models** run on the CPU through llama.cpp. It's a git submodule at `app/src/main/cpp/llama.cpp`, with the JNI bridge in `app/src/main/cpp/llama_bridge.cpp`. NDK 28.2.13676358.
- **Image generation** uses stable-diffusion.cpp, a submodule in the `imagegen/` module.
- **`webshell/`** is the module used for APK export of Code projects.
- **Unit tests:** JUnit 4 in `app/src/test/java/com/nikunj/gemmabuilder/`.

## Project Structure

Paths are under `app/src/main/java/com/nikunj/gemmabuilder/`.

- **`viewmodel/BuilderViewModel.kt`:** the central ViewModel. It holds the chat list (`conversations`), `BuilderUiState`, model loading, `generate()` and `generateAssistantReply`, web research (`runWebResearch`), and task commands (`applyTaskCommand`).
- **`model/BuilderModels.kt`:** `BuilderUiState`, the `BuilderEngine` interface and data types.
- **`engine/`:**
  - `LiteRtGemmaEngine.kt` (GPU) and `LlamaCppEngine.kt` (CPU; the KV cache type is passed as an ordinal: 0 = F16, 1 = Q8_0).
  - `RemoteEngine.kt` for home-server models.
  - `ImageGenerator.kt`.
- **`data/`:**
  - `ModelCatalog.kt`: the downloadable models and `modelCapabilities()`.
  - `ProjectStorage.kt`: SharedPreferences settings, imported models in `filesDir/models/imported/`, and the auto-unload setting.
  - `HuggingFace.kt`: Hugging Face search (`searchHuggingFace`, GGUF repos with parameter counts from `expand[]=gguf`), file listing (`huggingFaceFiles`, which skips mmproj and split files and uses `lfs.oid` as the SHA-256), and `HfDownloads`, a prefs registry that turns a picked file into a `CatalogModel` with an `hf:` ID. The UI is `ui/HuggingFaceSearch.kt` in the Models tab.
  - `Tasks.kt`: `ScheduledTask`, the stopwatch, and the chat command parser `taskCommandFrom()`.
  - `TaskRunner.kt`: AlarmManager alarms (`TaskAlarms`), notifications (`TaskNotifications`), and `TaskRunnerService`, which runs scheduled assistant tasks.
  - `web/WebTools.kt`: search (DuckDuckGo with a Bing fallback), page fetching, `WebPolicy`, `chatNeedsWeb()` and `linksIn()`. `web/WebViewReader.kt` reads JS-heavy pages.
  - `PriceTracking.kt`: product price extraction and price history in `filesDir/price_history/`.
  - `RichCards.kt`: card detection (`cardKindFor`), extraction prompts and validation, and `richBlocksFor()`.
  - `Speech.kt`: text-to-speech and `VoiceInput` speech recognition.
  - `ApiServer.kt`: the local API server (`ApiServerService`) and `openAiMessagesToPrompt`. `ToolCalling.kt`: tool definitions in the prompt, and `parseToolCalls`, which reads the call formats models write.
  - `DeviceCluster.kt`: Combine devices. `ClusterWorkerService` (the sharing side, in the `:cluster` process), `DeviceCluster` (pairing, relays, `prepareForLoad`), and `CLUSTER_PROTOCOL`.
  - `ChatDocuments.kt`, `Memory.kt`, `ApkExport.kt`, and others.
- **`ui/`:**
  - `AppShell.kt`: navigation, the chats drawer and screen wiring. It also reacts to `AppEvents` (notification taps, and `assist` from the digital assistant).
  - `ModelDownloads.kt`: the Models page. `CombineDevices.kt` and `HuggingFaceSearch.kt` are sections of it.
  - `TasksScreen.kt`: Scheduled tasks, Memory and Reminders.
  - `SettingsAndFiles.kt`: Settings, the API server card (`ApiServerSetting`) and the digital assistant row (`DigitalAssistantSetting`).
  - `VoiceMic.kt`: the mic button state (`rememberVoiceMic`).
  - `chat/`: `AssistantChatScreen.kt`, `RichMarkdown.kt` (markdown renderer), `RichBlocks.kt` and `RichCardTypes.kt` (card and chart UI), and `ChatClocks.kt` (in-chat timers and stopwatch).
- **`docs/assets/`:** the icon and the card screenshots used in the README and release notes.

## Architecture

- **One engine at a time:** the ViewModel holds a single `engine: BuilderEngine`. `DemoBuilderEngine` means no model is loaded. `EngineHolder` (in `TaskRunner.kt`) shares the loaded engine with scheduled tasks and the API server.
- **Chat flow (`generateAssistantReply`):**
  1. Memory commands, image prompts and task commands are handled by the app, not the model.
  2. Then web research runs if it's needed.
  3. Then the model streams its reply.
  4. Then cards are added (`richBlocksFor`), then the Sources list.
- **Web research:** links pasted in a message are read directly, with no search. Otherwise it searches and reads up to `MAX_WEB_PAGES`, one page per site for search results. Pages are fetched directly first and fall back to a WebView reader.
- **Cards:**
  - A card is a fenced ```` ```card ```` / ```` ```chart ```` JSON block inside the reply text.
  - `RichMarkdown` renders those blocks as native UI. If the JSON can't be read, it falls back to showing the code.
  - The model only extracts JSON from text it was given, and the app checks every number against the source (`priceOnPage` / `numberOnPage`).
  - News cards are built from search results without the model.
  - `speakableText()` strips card blocks before text-to-speech and notifications.
- **Scheduled tasks:**
  - `TaskAlarms.schedule` saves the task (in `tasks.json`) and sets an exact alarm.
  - `TaskRunnerService` runs it, saves the result as a "⏰ <task>" chat and posts a notification.
  - Tasks store the `chatId` they were created from. Rescheduling ("actually make it 9am") and notification taps use it.
- **Chat commands** in `taskCommandFrom()` (in `Tasks.kt`): timers, reminders, the stopwatch, scheduled tasks and `Reschedule`. Polite openings like "could you please" are stripped first. A reminder that asks for writing ("…and add a mindful note") becomes an assistant task.
- **Idle auto-unload:** the model unloads after `autoUnloadSeconds` without use (default 60; set in Settings). The Models page has an Unload button.
- **Digital assistant:** `MainActivity` handles `ACTION_ASSIST` and `VOICE_COMMAND` and sets `AppEvents.assist` (only on a fresh launch). `AppShell` opens a new chat, or the open one if it's empty, then sets `AppEvents.listenNow`, and `AssistantChatScreen` starts the mic. Nothing happens while a reply is running.

## Development Commands

- **Build and test:**
  ```
  gradle testReleaseUnitTest assembleRelease --console=plain -q
  ```
  - For a build that includes Vulkan, use `tools\gradle-vulkan.bat` instead (see "Vulkan GPU option").
  - Set `ANDROID_HOME` to the Android SDK (on the owner's machine, `C:\Users\Nikunj\Android\Sdk`).
  - There's no Gradle wrapper on that machine. `gradle` on the Bash PATH is 8.14.8 (`C:/Gradle/gradle-8.14.8`) and builds with `--offline`; AGP 8.12.1 needs Gradle 8.13 or newer.
- **APK output:** `app/build/outputs/apk/release/app-release.apk`. It's signed only when `keystore.properties` exists.
- **Verify the signature:**
  ```
  apksigner verify --print-certs app-release.apk
  ```
  The expected certificate SHA-256 starts with `ad1dbbc3`.
- **Install on a device:**
  ```
  adb -t <transport_id> install -r <apk>
  ```
  The owner's test devices (see HANDOFF.md › Additional Context) are a Samsung S26 Ultra (SM-S948U1), a Pixel 8 Pro, a Lenovo Idea Tab Pro (TB390FU) and an onn 8 Core tablet (model number 36018340), all over wireless adb. The S25 is gone.
- **Release flow** (only when the owner asks):
  1. Bump `versionCode`/`versionName` in `app/build.gradle.kts` and in the README's Build Notes.
  2. Build with `tools\gradle-vulkan.bat`, with `hexagon-libs/` moved aside; verify the signature and that `libggml-vulkan.so` is in the APK.
  3. Commit and push to `main`.
  4. Create the release:
     ```
     gh release create vX.Y.Z Mochu.AI.vX.Y.Z.apk --target main --title ... --notes-file ...
     ```
  5. Install on the phones.

## Runbook: "build and install the NPU version on <phone>"

**Owner's standing rule (2026-12-03): the S26 always gets the NPU build.** Never install the public release APK on it; after a release, build again with `hexagon-libs/` present and install that.

When the owner says this, do steps 1-6 without asking for each one. It does **not** cover running models on the NPU, changing the app's settings, uninstalling, or publishing a release. Commands are for Git Bash in the repository root.

1. **Pick the phone** with `adb devices -l`, match the name the owner gave by `model:` and use `adb -s <serial>` on every command. Never take "the first device": the S26 (`model:SM_S948U1`) and Pixel are often both connected, and one phone can be listed twice (IP and mDNS; either entry works). If it isn't listed or the name fits two phones, ask.
2. **Check the chip:** `adb -s <serial> shell getprop ro.soc.manufacturer` and `... getprop ro.soc.model` (also `ro.build.version.sdk`, which must be 31 or higher).
   - Not `QTI` (Google Tensor, MediaTek, Exynos): there is no Hexagon NPU. Say so and offer the normal build.
   - `SM8850` (v81) is the only chip tested. `SM8750` (v79), `SM8650` (v75) and `SM8550` (v73) have matching libraries but are untested; say that. For any other Snapdragon, find its Hexagon version first; only v73, v75, v79, v81 and v85 are built.
3. **Check the libraries** match the current source:
   ```sh
   (git -C app/src/main/cpp/llama.cpp rev-parse HEAD; cd app/src/main/cpp/patches && sha256sum *.patch) | diff - hexagon-libs/BUILT_FROM && echo LIBS_OK
   ```
   If the folder or `BUILT_FROM` is missing, or they differ, rebuild them (next section; needs Docker Desktop running, about 20 minutes, plus a 10 GB image download the first time, which needs the owner's OK). A leftover `hexagon-libs.off` is the same folder moved aside for a release: rename it back.
4. **Build:**
   ```sh
   export ANDROID_HOME='C:\Users\Nikunj\Android\Sdk'
   tools/gradle-vulkan.bat testReleaseUnitTest assembleRelease --offline --console=plain -q   # from Git Bash: MSYS_NO_PATHCONV=1 cmd.exe /c 'tools\gradle-vulkan.bat ...'
   ```
   Drop `--offline` on a machine that hasn't downloaded the dependencies. `keystore.properties` must exist, or the APK is unsigned (never print it).
5. **Verify** `app/build/outputs/apk/release/app-release.apk`: `unzip -l` shows `libggml-hexagon.so` and five `libggml-htp-v*.so`; `apksigner verify --print-certs` shows `ad1dbbc3...`. This APK is about 137 MB with Vulkan included.
6. **Install** only when the owner isn't using the phone (`adb -s <serial> shell dumpsys activity activities | grep topResumedActivity` shows what is in front; if unsure, ask):
   ```sh
   adb -s <serial> install -r app/build/outputs/apk/release/app-release.apk
   ```
   If it fails with a signature or version-downgrade error, stop and ask. **Never uninstall to get around it**: that deletes chats and imported models.
7. **Tell the owner** how to turn it on: Models > Advanced settings > GPU > **Hexagon NPU (experimental)**, with a GGUF model of at most 2.7 GB (Q4_0 is what was tested). The chat header then shows NPU. The choice appears whenever the libraries are in the APK, whatever the chip. Ask before running a model on the NPU yourself, and warn that on an untested chip the first run could crash or reboot the phone.

Installing the GitHub release over this build removes the NPU option.

## Hexagon NPU libraries (optional)

**Why a fresh checkout has no Hexagon:** the NPU option needs six compiled libraries. Part of them runs on the Snapdragon DSP and needs Qualcomm's Hexagon SDK, which the Android NDK and the normal Gradle build don't include. They were built once in a Docker image and copied into `hexagon-libs/`, which `.gitignore` excludes (about 20 MB of binaries tied to one llama.cpp version). The app code is committed; the libraries are not. Without the folder the build works as before and the option is hidden.

**With the folder present, every build includes Hexagon, release builds too.** Gradle then also extracts native libraries on install and leaves the `htp` files unstripped (`app/build.gradle.kts`). Delete or rename `hexagon-libs/` to build a release without it. The owner chose to publish releases **without** them (v2.4.7), so move the folder aside before a release build and put it back after.

**License check (2026-12-02, not legal advice, not settled):** llama.cpp is MIT, and its own release workflow (`.github/workflows/release.yml`, job `android-arm64-snapdragon`) builds in the same v0.8 image and publishes the result with only llama.cpp's `LICENSE` (asset `llama-b12917-bin-android-arm64-snapdragon.tar.gz`; its contents were not downloaded and inspected). The image holds Hexagon SDK 6.7.0.0 with no SDK license agreement that a file-name search found; the tools' `NOTICE.txt` says use is "subject to the terms of your license from Qualcomm", and SDK headers such as `incs/remote.h` are marked confidential and proprietary. No Qualcomm statement allowing or forbidding redistribution of the built libraries was found. To settle it, read the license shown when downloading the SDK from Qualcomm, or ask Qualcomm.

**What was used (2026-12-02):** llama.cpp b12917 (commit `b9073e548`, with Mochu's patches), Docker Desktop on Windows, image `ghcr.io/snapdragon-toolchain/arm64-android:v0.8` (`linux/amd64`, about 10 GB), llama.cpp's preset `arm64-android-snapdragon-release` (`docs/backend/snapdragon/`).

**Rebuild them** (needed after every llama.cpp bump or change to a patch, because `libggml-hexagon.so` must match the app's `libggml-base.so`):

1. Build the app once with Gradle first, so `app/src/main/cpp/patches/*.patch` are applied to the submodule's working tree.
2. Make an output folder with a short path, such as `C:/b/sd`, and save this as `build.sh` in it (LF line endings):
   ```sh
   set -e
   mkdir -p /workspace && cp -r /src /workspace/llama.cpp
   cd /workspace/llama.cpp
   cp docs/backend/snapdragon/CMakeUserPresets.json .
   cmake --preset arm64-android-snapdragon-release -B /out/build
   cmake --build /out/build --target llama-bench htp-v85 htp-v81 htp-v79 htp-v75 htp-v73 -j 16
   ```
   Name the `htp-v*` targets: with `llama-bench` alone the DSP libraries are not built. A build takes about 20 minutes. (This is the script that was used, trimmed of the failed install step and its fallbacks; the trimmed form has not been re-run.)
3. Run it from Git Bash in the repository root:
   ```sh
   MSYS_NO_PATHCONV=1 docker run --rm --platform linux/amd64 \
     -v "$(pwd -W)/app/src/main/cpp/llama.cpp:/src:ro" -v "C:/b/sd:/out" \
     ghcr.io/snapdragon-toolchain/arm64-android:v0.8 bash /out/build.sh
   ```
4. Copy the results (`cmake --install` failed at a late step here, so take them from the build tree):
   ```sh
   mkdir -p hexagon-libs/arm64-v8a
   cp C:/b/sd/build/bin/libggml-hexagon.so C:/b/sd/build/ggml/src/ggml-hexagon/libggml-htp-v*.so hexagon-libs/arm64-v8a/
   ```
5. Record what they were built from (the runbook above checks this):
   ```sh
   (git -C app/src/main/cpp/llama.cpp rev-parse HEAD; cd app/src/main/cpp/patches && sha256sum *.patch) > hexagon-libs/BUILT_FROM
   ```
6. `gradle testReleaseUnitTest assembleRelease`, then check the APK: `unzip -l app-release.apk | grep -E "hexagon|htp"` should list `libggml-hexagon.so` and the five `htp` files.

**How the app uses them:** `GpuMode.HEXAGON` (native `gpu_mode` 3) in Models > Advanced settings; the manifest declares `libcdsprpc.so`; `llama_bridge.cpp` loads the library and registers it with `ggml_backend_hexagon_reg` (it is built without `GGML_BACKEND_DL`). Guards: model file at most 2.7 GB and 35% of RAM, 8K context, F16 KV, no saved prompt cache.

**Safety:** an oversize model on the DSP (10 GB, from llama-bench) most likely kernel-panicked the S26. Don't loosen the size limit without testing on a spare device, and ask the owner before DSP tests on their phone.

**Tested only on the Galaxy S26 Ultra (v81).** One short prompt each: Qwen3.5-4B Q4_0 22.5 tok/s and 0.80 s to first token (CPU 13.5, 5.60 s); LFM3 1.7B Q4_0 about 56 tok/s and 0.29 s (CPU 45.5, 0.10 s). Open: long prompts, load time, other Snapdragon generations, and building the libraries for releases automatically.

## Vulkan GPU option (experimental)

- **Build with `tools\gradle-vulkan.bat testReleaseUnitTest assembleRelease --offline`** (Windows). Vulkan compiles its shaders with a program built for the PC, so it needs Visual Studio Build Tools with C++; the script enters that environment, runs Gradle with `--no-daemon` and puts the native build in `C:/b/cxx` (short paths). Plain `gradle` on Windows still works but **leaves Vulkan out** (CMake warning only). On Linux or macOS plain `gradle` includes it if `g++`/`clang++` is on the PATH (not tried).
- Headers are submodules: `app/src/main/cpp/Vulkan-Headers` (v1.4.369) and `SPIRV-Headers`; `glslc` comes from the NDK. Wiring is in `app/src/main/cpp/CMakeLists.txt`.
- **Always check a release APK:** `unzip -l app-release.apk | grep libggml-vulkan`. It adds about 21 MB (APK 215.6 MB without Hexagon).
- `llama_bridge.cpp` must accept `GGML_BACKEND_DEVICE_TYPE_IGPU`: phone GPUs report as integrated, and accepting only `GPU` silently fell back to the CPU.
- **Measured on the Pixel 8 Pro (Mali-G715, LFM2.5 1.2B Q4_0, one run each):** all 17 layers on the GPU, no crash, but not faster. Short prompt, cold: Vulkan 1.68 s to first token, 23.7 tok/s; CPU 2.49 s, 25.3. Warm: Vulkan 0.81 s, 22.5; CPU 0.22 s, 25.0. Longer prompt (about 720 tokens of context in all): Vulkan 6.63 s, 22.6, total 10.2 s; CPU 2.48 s, 20.3, total 7.7 s. Kept because other GPUs may do better; not tried on any other.
- Open: a driver that crashes natively would crash the app, and the saved setting is applied again on the next load; there is no automatic switch back to Off.

## Important Decisions

- **Browser actions** use a foreground WebView snapshot of visible, same-origin HTTPS links, native disclosure sections and eligible search inputs. The on-device model receives action types and bounded labels and returns a candidate number. The user reviews the destination or control before applying it. Browser code rechecks native controls against their document and current metadata, fills only text entered in the review dialog, and leaves form submission to the user. Cookie values, existing field values and model-generated scripts are excluded from the action path. Remote and cluster inference are disabled for actions. Arbitrary JavaScript click handlers can have side effects that cannot be determined from labels and require site-specific integration.
- **Browser prerendering** uses the existing Jetpack WebKit API where supported. The user can preload a suggested link from its review dialog. Canceling the dialog cancels speculative loading, and Open link still works through ordinary navigation when prerendering is unavailable or fails.
- **Wikipedia mobile actions** bind to the exact `https://en.m.wikipedia.org` origin. The menu action checks Minerva's label and checkbox against the current document before opening it. The article search action opens a fixed Wikipedia endpoint with the user's approved, URL-encoded query.
- **Rendered page data** includes bounded Product and Recipe JSON-LD alongside readable text. Web research and shopping cards can use it, and structured price validation checks only fields extracted from Product offers. Browser page options use the existing Jetpack WebKit dependency to clear data for one site where the installed WebView supports it.

- **Saved remote APIs** (`data/RemoteConnections.kt`) keep named connections separately from the active remote model. The first read imports the previous single-server configuration. Each profile keeps its own key, context override and last-used model, including when multiple profiles share the same URL. The Models screen fetches model IDs for the chosen API after Connect and clears those results when the connection or credentials change. Existing remote engine and phone fallback settings still apply to the active model.

- **Repetition detection requires consecutive identical blocks** (`data/Repetition.kt`). Counting occurrences of a shared 40-character snippet falsely stopped valid generated code with similar prefixes. Keep streaming-prefix regression tests alongside tests for actual loops.
- **Chat image requests include common Spanish phrases** (`imagePromptFrom` in `engine/ImageGenerator.kt`). The parser routes them directly to the image model and retains the Spanish description; it does not translate it. Image models trained mostly on English may interpret it less accurately. This works without loading a chat model or requiring network access.
- **Code-request undo** (`ProjectUndo.kt`) keeps the latest changed request's before/after project snapshots under `filesDir/project_undo`, outside the project and exports. Undo preflights all affected files against the post-request snapshot and refuses if any was changed later. A request that changes nothing leaves the previous undo point intact. Only the latest changed request is retained, and pending snapshots are not recovered after process death.
- **Focused code context** (`FocusedProjectContext.kt`) selects bounded verbatim excerpts by request terms and filenames. Focused edit requests get a file inventory and excerpts instead of the full project snapshot; continued sessions append excerpts while retaining the existing KV session when safe. This is heuristic retrieval, not autonomous file tools. Existing-file whole rewrites are blocked for focused edits unless explicitly requested, and ambiguous find/replace matches are rejected.
- **HTML from Chat can open in Browser:** `HtmlPreview.kt` recognizes direct preview requests and finds a complete HTML fence in recent assistant messages; the user can also tap the play button on a complete HTML block. The browser loads the document in memory with an opaque origin; it is not a Code project and has no local project files. In Code, a direct run/preview request opens that project's preview panel. LFM3's native XML `edit_file` call is parsed alongside Code's normal action format; unsupported tool calls are retried instead of shown as a completed answer.
- **Code model retries:** LFM3 can reuse an old snippet after a successful edit or emit malformed tool calls. A successful edit resets the model's project session so the next request gets current files; native `new_text` is accepted as well as `new`. Stop after two invalid edit attempts across failure types and report the actual attempt count. A no-op edit shows the existing preview. LFM3 still failed to edit an existing hello-world project in device testing; Gemma 4 E2B completed the same test.
- **The digital assistant is an `ACTION_ASSIST` activity, not a VoiceInteractionService.** That's enough for Android's assistant role (Samsung lists Mochu next to ChatGPT), and the system opens `MainActivity` in its own task. A VoiceInteractionService would launch a second assistant-type activity with its own ViewModel and could load a second model. Apps can't request the assistant role themselves, so Settings opens Android's assistant screen instead.
- **Combine devices checks Mochu versions** (`CLUSTER_PROTOCOL` in `DeviceCluster.kt`). Devices must speak the same llama.cpp RPC protocol, so a device on another version is told to update and is skipped, rather than failing inside llama.cpp. When a llama.cpp update changes `RPC_PROTO_MAJOR_VERSION`, update `CLUSTER_PROTOCOL` (a unit test enforces it) and say in the release notes that every device needs the update.
- **Updating llama.cpp:** move the submodule to a release tag (`bNNNNN`), not to master's tip. Mochu's patched RPC copy in `app/src/main/cpp/CMakeLists.txt` swaps only `ggml-rpc.cpp` within upstream's own source list, and fails loudly if one of its four patches no longer applies. A new architecture loads as soon as llama.cpp supports it; there's no allowlist in the app.
- **Inkling 2 on ARM (llama.cpp b12917):** upstream registers a few small F32 Inkling tensors (`attn_rel_bias`, `attn_res_query`, `ffn_res_query`, `output_res_query`, `loop_msg_query`) as MUL_MAT weights, but the graph pads one and uses the others as the second matmul operand. On ARM the KleidiAI repack buffer takes them and the scheduler aborts (`GGML_ASSERT(*cur_backend_id != -1)` in `ggml_backend_sched_split_graph`). `CMakeLists.txt` builds `llama-arch.cpp` from a patched copy that registers them as GGML_OP_SCALE so they stay in a plain CPU buffer; it warns if upstream text changes. If a future Inkling-like model aborts the same way, find the node with a temporary `GGML_ABORT` before that assert and add its tensor to the list. `nativeInitBackends` now logs ggml abort messages to logcat tag `ondevice-llama` (Android drops stderr).
- **Inkling output format:** it writes `<|message_model|><|content_thinking|>…<|end_message|><|message_model|><|content_text|>answer<|end_message|>`. `ThinkTagTranslator` rewrites that to `<think>…</think>`.
- **Ternary Bonsai (PTQ1_0) is a build-time patch** (`app/src/main/cpp/patches/ptq1_0.patch`). Upstream llama.cpp does not know Prism's PTQ1_0 (GGUF type 143, 128-wide base-3 blocks, 28 bytes each), so CMake applies the patch to the submodule worktree with `git apply --ignore-whitespace` (skipped if it is already applied, fatal if it no longer applies) instead of moving the submodule to a fork. The type maps to GGML type 44; `ggml-cpu/arch/arm/quants.c` has the NEON dot against Q8_0. It works but is slow (about 1.3 tok/s on the S26 for the 27B) because decoding the trits is compute-bound and prompt reading gets no batching benefit. A faster path would repack to 2-bit or add a multi-column GEMM.
- **Expert prefetch makes a MoE model bigger than RAM usable** (`app/src/main/cpp/patches/moe_prefetch.patch`, applied by CMake like the Bonsai patch). Measured on the S26 with Ornith 1.5 35B-A3B IQ2_XXS (9.54 GiB, only ~5.7 GB fits the page cache): plain mmap decodes at 0.3-0.8 tok/s because every miss is one blocking 4 KB page fault (~60k per token, latency-bound, not bandwidth-bound). `LLAMA_MOE_PREFETCH` adds a ggml custom op after the top-k that passes the ids through and calls `madvise(MADV_WILLNEED)` on each chosen expert's slice of the gate/up/down tensors, so storage serves them in parallel: decode 4-8 tok/s (about 5 steady with llama-bench, 7.0-7.6 in the app on the S26), prompt 12 tok/s, faults down ~12x, text identical (it only hints the kernel). `llama_bridge.cpp` (`nativeLoad`) sets `LLAMA_MOE_PREFETCH=2` only when the model file is bigger than 60% of physical RAM and Combine devices is off, so models that fit in RAM are untouched. The op is only built when every expert tensor is in a host buffer. Threads: 4-6 were best, 8 was worse (2.6 vs 4.3 tok/s), and `fastCoreCount()` caps at 6. Tried and removed: a router bonus for experts already in the page cache (mincore; fewer faults but no speed gain with prefetch, and it changes the text) and a next-layer lookahead (layer l+1 router on layer l input; no gain, more faults). Beating ~7 tok/s probably needs a trained expert predictor as in Millie 2.
- **GPU (Vulkan) does not help on the S26 (Adreno 840).** llama.cpp Vulkan build, Qwen3.5-4B Q4_0: decode 21 tok/s vs 19.5 on the KleidiAI CPU build, prompt 27 tok/s vs 103 on CPU (the driver reports no int-dot or matrix cores). The GPU cannot stream experts from the mmap either. OpenCL (Adreno kernels) reads prompts about 2x faster than CPU (247 vs 125 tok/s) with equal decode; it is the "Auto" GPU option in Advanced settings (default Off, because short chats start slower). Hexagon DSP (HTP0, v81) on the same model: prompt 1375 tok/s, decode 22.9 vs 17.2 CPU; since added as an experimental option (see "Hexagon NPU libraries" above).
- **System-prompt cache** (`llama_bridge.cpp`, `nativeSendUser`): on a fresh chat the system prompt is read first, its state saved with `llama_state_seq_save_file` as `<model>.syscache.<hash>`, and later chats load it instead of re-reading. The prefill loop must stop exactly at the system-prompt boundary and continue from there (`next = end`); the first version skipped tokens after the save point and every decode failed. The file is discarded if tokens or size do not match. Disabled with Combine devices. The prompt is about 340 tokens in Chat and about 900 in Code. Where it ends is found through the chat template (`prompt_prefix.h`, also used for checkpoints): some templates refuse to render without a user message (the regular Qwen3.5 4B file) or put the system prompt inside the first user turn (Gemma 2), so two stand-in user messages are rendered and their shared start is used. C++ logic like this is tested on the PC with `tools\test-native.bat` (`app/src/test/cpp/`), which Gradle does not run.
- **Prompt-reading progress:** prompts are read in 32-token pieces and `nativePrefillProgress` returns {read, total} for the tokens not already cached; `LlamaCppEngine` polls it every 300 ms into `BuilderEngine.prefillProgress`, and the Chat screen shows "Reading prompt n/total · %" beside the thinking dots. Only llama.cpp (GGUF) models report it; LiteRT and remote models do not.
- **Model names show their format:** `modelFormatLabel(fileName)` returns "GGUF" or "LiteRT" and is appended to names in Chat, Code and Models (image models are left alone).
- **API tool calling is done in the prompt, not by each runtime's chat template** (`data/ToolCalling.kt`). Every engine (LiteRT, GGUF, home server, combined devices) gets the same `<tool_call>{"name","arguments"}</tool_call>` format, and only function names the client offered come back as calls. Gemma 4 sometimes ignores that and writes its native `<|tool_call>call:name{key:<|"|>value<|"|>}<tool_call|>` format instead, so the parser reads both. LFM2 does the same with `<|tool_call_start|>[fn(key="value")]<|tool_call_end|>`, and small models improvise `<name>fn</name>` followed by JSON, so those are read too. Qwen3 follows `<tool_call>` best.
- **Planned in-app tools (not built yet):** if the model is ever allowed to pick tools in chat, it should be an opt-in setting with read-only tools only, such as web search, reading a page, the calculator, date and time, or reading Memory. Anything that writes (reminders, tasks, sending, deleting, webhooks) stays with the app's own parsers or needs the user to tap to confirm. Small models call tools unreliably and claim actions they didn't take, and web pages can carry instructions (prompt injection), so a read-only tool can at worst give a wrong answer.
- **Cards are text blocks, not a separate message type,** so they're saved with chats, copy as text, and fall back gracefully.
- **Card numbers must appear in the source.** Small models invent prices and scores, so unverified values are dropped rather than shown.
- **Price history is only Mochu's own checks.** Points within 10 minutes replace each other. A store's "typical/list price" is read from labeled text on the page and shown as a reference, not as a history point.
- **Task, timer, reminder and memory commands are parsed by the app.** Models often claim they set a reminder when they didn't, so these never go to the model.
- **The Models page has a fixed order:** "Loaded model" first, then LiteRT, then GGUF, then Image generation. Using a model scrolls up to Loaded model.
- **Follow-up turns and cache checkpoints** (`llama_bridge.cpp`): each turn re-renders the whole chat and keeps the cached prefix that still matches. Plain KV models just drop the tail. Recurrent/hybrid models (LFM, Qwen3.5/3.6, Ornith) can't, and the next prompt differs where the last reply was written (templates re-render it), so the old code cleared everything and re-read the whole chat. Like llama-server, we now copy the non-rewindable part (`LLAMA_STATE_SEQ_FLAGS_PARTIAL_ONLY`) to RAM just before and just after each user message (`MAX_CHECKPOINTS` 3), restore the newest one that fits, and re-read from there (normally the last reply plus the new message). Used when `common_context_can_seq_rm` is not `PART` or the model has a sliding window (Gemma). Any `llama_memory_clear` must also clear `checkpoints`. Logcat tag `ondevice-llama`: "Prompt of N tokens: R already in the cache, M to read." and "Checkpoint at ...".
  - Full re-reads that remain by design: model unloaded (idle auto-unload defaults to 60 s), stopped or failed reply, web or document turn, photo turn and the one after it, rich-card extraction, nearly full window, changed memory or thinking settings.
- **Appearance** (`ui/theme/Theme.kt`, `OnDeviceRoot`): pref `themeMode` (system, light, dark, black = pure black AMOLED) and `colorTheme` (`ColorTheme` keys) in the `settings` preferences of each device; nothing syncs them. `brandColors` builds the scheme (Indigo is the original palette, others tint surfaces), `pureBlack()` is applied on top, also over wallpaper colors. The live thinking preview has a fixed height on purpose: a changing height made the screen bob. The Speculative decoding / MTP switch affects LiteRT only.
- **MTP (GGUF)** (`llama_bridge.cpp`): on automatically for any GGUF that has MTP/NextN heads inside, CPU only (off with GPU, NPU or Combine devices); the Settings switch is LiteRT only. `llama_model_params.load_mtp` must be set before loading, or creating the MTP context aborts. The target context gets `n_rs_seq = 2` and 3 outputs; a second `LLAMA_CONTEXT_TYPE_MTP` context drafts. `decode_batch` must be used for every target decode so the drafter follows; `draft_step` verifies up to `MTP_DRAFT` = 2 guesses (4 was slower) and removes rejected ones; `settle_cache` before injecting text. Photo turns switch drafting off until the next turn that starts from an empty cache. Checkpoints carry the drafter's state; saved system-prompt caches have a second `.mtp` file. Models whose cache can't drop rejected tokens run without MTP. Drafters shipped as a separate file (Gemma 4 `mtp-*.gguf`) are not loaded.
- **Speculative decoding measurements (2026-12-03, S26, CPU, 4 threads, llama-server b12917 outside Mochu, thinking off, two prompts).** Qwen3.5 4B Q4_0, tokens/s. Current file without guessing: normal question 15.6-18.4 (median 16.7), code rewrite 15.2-17.0 (15.8). `unsloth/Qwen3.5-4B-MTP-GGUF` Q4_0 with `draft-mtp`, n-max 2, four runs: question 17.8, 18.9, 19.7, 10.3 (median 18.4; the slow run is unexplained), rewrite 22.2-25.1 (median 24.7). Same file with MTP off, one run: 14.9 / 13.3. n-max 4, one run: 10.6 / 18.8. n-gram (`ngram-simple`, `ngram-mod`), one run each: no drafts on the question, rewrite slower (9.6, 10.9): don't add it. Memory readings varied too much to give MTP's extra cost. MTP has since been built into Mochu (next item); in-app results are in HANDOFF 2026-12-03. Pitfalls when benchmarking over adb: use `cd dir; nohup ... < /dev/null &`, stop with `pkill llama-server`, and check the log for "couldn't bind".
- **KV cache options are F16 and Q8_0 only.** Q4_0 was removed because it hurt answer quality.
- **Qwen2.5 Coder was removed** from the catalog.
- **Imported models** each get their own file in `models/imported/`. Several can coexist.
- **Hugging Face downloads** reuse `ModelDownloadService` (resume, SHA-256 check) through `hf:` IDs, then land in `models/imported/` and are used right away. Downloads are in external app storage and imported models in internal storage, so the service copies when a rename fails across the two file systems. Search results show an estimated Q4 size (about 4.85 bits per weight), because Hugging Face gives no per-repo size.
- **Timers and the stopwatch** live in the chat that started them (`ChatClocks`), not on the Tasks page.
- **Voice** uses on-device recognition first. On errors 12/13 (language pack missing), it asks Android to download the pack and falls back to the standard recognizer.
- **The chat box placeholder** is always "Message Mochu…". Web search state shows only on the globe button.

## Known Issues and Pitfalls

- **The in-app Browser blocks non-http redirects** (`WebPolicy`). Buttons that open other apps, like Maps, must use `context.startActivity(Intent)` directly. `LocalUriHandler` goes through the in-app browser.
- **DuckDuckGo sometimes asks for a bot check.** Bing is the fallback, and scheduled tasks retry once after a minute.
- **Amazon and other stores sometimes show bot checks.** Then no price card is shown, only the text answer.
- **News cards** list search results, which are often section pages ("AI News | Reuters") rather than single articles.
- **Small models copy example values** from JSON prompts ("next game, or null"). `RichCards.kt` filters known example values, so keep prompt examples realistic.
- **A starting service** that doesn't call `startForeground` in time crashes (`ForegroundServiceDidNotStartInTimeException`). `ReplyKeepAliveService` uses a delayed start for this reason.
- **`mergeDexRelease` occasionally fails** with a transient error. Rerunning the build fixes it.
- **Shell edits with `node -e` or heredocs break on apostrophes and backslashes.** Write a script file, or use an editor tool, for multi-line Kotlin edits.
- **adb transport ids change** when the adb server restarts. Look them up again with `adb devices -l`.
- **Test devices lock themselves with a PIN** after a few minutes. Agents must not enter PINs, so check `dumpsys window | grep isKeyguardShowing` and ask the owner to unlock.
- **The owner's PC has Git Bash but no Python or `bc`.** Use `awk` for math. Set `MSYS_NO_PATHCONV=1` before adb commands with device paths like `/sdcard/...`.
- **On a tablet, swiping down from near the top** opens Quick Settings instead of scrolling the app. Start scroll swipes lower on the screen.
- **When testing on the phone,** a "Stop" button gap can end a wait loop early, while a card is still being made. Wait for several quiet checks in a row.

## Conventions

- Comments explain *why* in plain words. User-facing strings are short, friendly sentences.
- New behavior gets a unit test when it's parsing or logic (`TasksTest`, `RichCardsTest`, `PriceTrackingTest`, `WebToolsTest`, `ToolCallingTest`, `DeviceClusterTest`).
- Release notes and README use plain language, headings and emoji bullets, with screenshots in `docs/assets/`.
