// JNI bridge between LlamaCppEngine (Kotlin) and llama.cpp for running .gguf models.
//
// Each loaded model gets one Session. A session keeps the chat messages and the tokens that are
// currently in the KV cache. Every user turn re-renders the whole chat with the model's own chat
// template and only decodes the part that differs from the cache, so follow-up turns (and fresh
// chats that start with the same system prompt) skip re-processing the shared prefix.

#include <android/log.h>
#include <dlfcn.h>
#include <jni.h>
#include <unistd.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstring>
#include <deque>
#include <filesystem>
#include <mutex>
#include <thread>
#include <string>
#include <vector>

#include "chat.h"
#include "common.h"
#include "ggml-backend.h"
#include "gguf.h"
#include "llama.h"
#include "sampling.h"
#include "speculative.h"
#include "mtmd.h"
#include "mtmd-helper.h"
#include "prompt_prefix.h"

#define LOG_TAG "ondevice-llama"
#define LOGi(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGw(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGe(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

constexpr int BATCH_SIZE = 512;
// The prompt is read in pieces this big so the app can show how far along it is.
constexpr int PREFILL_CHUNK = 32;
constexpr size_t MAX_CHECKPOINTS = 3;
// MTP guesses per step. On the S26, two were faster than none with Qwen3.5 4B and four were slower.
constexpr int MTP_DRAFT = 2;

// Return codes shared with LlamaCppNative.kt.
constexpr int SEND_OK = 0;
constexpr int SEND_TEMPLATE_FAILED = 1;
constexpr int SEND_DECODE_FAILED = 2;
constexpr int SEND_CONTEXT_FULL = 3;

// CPU backend builds produced by GGML_CPU_ALL_VARIANTS, best first.
const char *const CPU_VARIANTS[] = {
        "libggml-cpu-android_armv9.2_2.so",
        "libggml-cpu-android_armv9.2_1.so",
        "libggml-cpu-android_armv9.0_1.so",
        "libggml-cpu-android_armv8.6_1.so",
        "libggml-cpu-android_armv8.2_2.so",
        "libggml-cpu-android_armv8.2_1.so",
        "libggml-cpu-android_armv8.0_1.so",
};

// A copy, in RAM, of the memory that can't be rewound, taken after n_tokens tokens of the chat.
struct Checkpoint {
    size_t n_tokens = 0;
    std::vector<uint8_t> data;
    std::vector<uint8_t> draft_state;  // what the MTP drafter carries from the last of those tokens
};

struct Session {
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
    common_batch batch;
    common_chat_templates_ptr templates;
    bool jinja = true;                // false after a prompt had to be made with the built-in template
    common_sampler *sampler = nullptr;
    mtmd_context *mtmd = nullptr;     // vision encoder (mmproj), when the model has one

    std::vector<common_chat_msg> messages;
    std::vector<llama_token> cached;  // tokens currently in the KV cache (sequence 0)
    // Hybrid, recurrent and sliding-window models (LFM, Qwen3.5, Gemma) can't just drop the end of their cache, and a
    // follow-up's prompt differs from it where the last reply was written. They keep checkpoints to go back to.
    bool needs_checkpoints = false;
    std::vector<Checkpoint> checkpoints;  // oldest (shortest) first
    std::string reply;                // assistant reply being generated
    std::string pending;              // trailing bytes of an incomplete UTF-8 character
    int max_output = 0;
    bool thinking = false;            // let reasoning models think first (their template decides how)
    std::string lead;                 // text to emit before the first token (a <think> the prompt opened)
    int generated = 0;
    bool generating = false;
    std::string cache_base;             // model path; saved system-prompt caches sit next to it
    int kv_type = 0;
    std::atomic<int> prefill_done{0};   // prompt tokens read so far this turn (not counting cached ones)
    std::atomic<int> prefill_total{0};  // prompt tokens this turn has to read; 0 when not reading
    long long kv_per_token = 0;       // KV bytes that grow with each token of context
    long long kv_fixed = 0;           // KV bytes that don't (sliding-window and recurrent state)

    // MTP: some GGUF files carry small extra heads that guess the next tokens. The model checks the guesses in one
    // pass, so the reply is the one it would have written anyway, only sooner when the guesses are right.
    llama_context *draft_ctx = nullptr;
    common_speculative *spec = nullptr;
    bool drafting = false;            // the drafter's cache matches ours (not after photos)
    std::deque<llama_token> unshown;  // sampled but not yet returned; all but the newest are in the cache
    bool has_next = false;            // the newest sampled token, [next], is not in the cache yet
    llama_token next = 0;
    int drafted = 0;
    int accepted = 0;
};

// Drops the drafter's cache from [pos] on.
void trim_draft(Session *s, size_t pos) {
    if (!s->draft_ctx) return;
    llama_memory_t mem = llama_get_memory(s->draft_ctx);
    if (pos == 0) llama_memory_clear(mem, false);
    else if (!llama_memory_seq_rm(mem, 0, static_cast<llama_pos>(pos), -1)) s->drafting = false;
}

// Reads s->batch into the model, and into the drafter when it is following along.
bool decode_batch(Session *s) {
    if (llama_process(s->ctx, LLAMA_PROCESS_TYPE_DECODE, s->batch.get()) != 0) return false;
    if (s->drafting && !common_speculative_process(s->spec, s->batch)) {
        LOGw("The MTP drafter failed; continuing without it.");
        s->drafting = false;
    }
    return true;
}

// Sets up MTP for a model that has the heads. Leaves the session without it if anything is missing.
void start_drafter(Session *s, const llama_context_params &target) {
    llama_context_params params = target;
    params.ctx_type = LLAMA_CONTEXT_TYPE_MTP;
    params.n_ctx = llama_n_ctx(s->ctx);
    params.n_rs_seq = 0;
    params.ctx_other = s->ctx;
    params.type_k = GGML_TYPE_F16;
    params.type_v = GGML_TYPE_F16;
    s->draft_ctx = llama_init_from_model(s->model, params);
    if (!s->draft_ctx) {
        LOGw("Could not create the MTP context.");
        return;
    }
    try {
        common_params_speculative spec;
        spec.types = {COMMON_SPECULATIVE_TYPE_DRAFT_MTP};
        spec.draft.n_max = MTP_DRAFT;
        spec.draft.ctx_tgt = s->ctx;
        spec.draft.ctx_dft = s->draft_ctx;
        s->spec = common_speculative_init(spec, 1);
    } catch (const std::exception &e) {
        LOGw("Could not start MTP: %s", e.what());
    }
    if (!s->spec) {
        llama_free(s->draft_ctx);
        s->draft_ctx = nullptr;
        return;
    }
    s->drafting = true;
    LOGi("MTP on: up to %d guesses per step.", MTP_DRAFT);
}

// KV cache sizes llama.cpp logs while creating a context ("size = X MiB (N cells, ..."), read back
// after the load so the app knows how much memory the context takes.
std::vector<std::pair<double, unsigned>> g_kv_lines;

void android_log_callback(ggml_log_level level, const char *text, void * /*user*/) {
    if (const char *at = strstr(text, "size = ")) {
        double mib = 0;
        unsigned cells = 0;
        if (sscanf(at, "size = %lf MiB (%u cells", &mib, &cells) == 2) g_kv_lines.emplace_back(mib, cells);
    }
    const int prio = level == GGML_LOG_LEVEL_ERROR ? ANDROID_LOG_ERROR
                   : level == GGML_LOG_LEVEL_WARN  ? ANDROID_LOG_WARN
                   : level == GGML_LOG_LEVEL_INFO  ? ANDROID_LOG_INFO
                                                   : ANDROID_LOG_DEBUG;
    __android_log_write(prio, LOG_TAG, text);
}

// The variant libraries live inside the APK, which has no directory ggml could scan, so score
// each one by name (the linker finds them in the APK) and register the best one this CPU supports.
std::string load_best_cpu_backend(const char *native_lib_dir) {
    const char *best = nullptr;
    int best_score = 0;
    for (const char *name : CPU_VARIANTS) {
        void *handle = dlopen(name, RTLD_NOW | RTLD_LOCAL);
        if (!handle) continue;
        auto score_fn = reinterpret_cast<int (*)()>(dlsym(handle, "ggml_backend_score"));
        const int score = score_fn ? score_fn() : 0;
        dlclose(handle);
        if (score > best_score) {
            best_score = score;
            best = name;
        }
    }
    if (best && ggml_backend_load(best)) return best;

    // Fallback for installs where native libraries are extracted to disk.
    ggml_backend_load_all_from_path(native_lib_dir);
    return ggml_backend_reg_count() > 0 ? "default" : "";
}

// Length of the longest prefix of [s] that does not end in the middle of a UTF-8 character.
size_t complete_utf8_prefix(const std::string &s) {
    const size_t n = s.size();
    for (size_t back = 1; back <= 4 && back <= n; back++) {
        const auto c = static_cast<unsigned char>(s[n - back]);
        if ((c & 0xC0) == 0x80) continue;  // continuation byte, keep looking for the lead byte
        const size_t expected = (c & 0x80) == 0x00 ? 1
                              : (c & 0xE0) == 0xC0 ? 2
                              : (c & 0xF0) == 0xE0 ? 3
                              : (c & 0xF8) == 0xF0 ? 4
                                                   : 1;  // invalid lead byte: pass it through
        return back >= expected ? n : n - back;
    }
    return n;
}

std::string render_chat(Session *s) {
    common_chat_templates_inputs inputs;
    inputs.messages = s->messages;
    inputs.add_generation_prompt = true;
    inputs.enable_thinking = s->thinking;
    // llama.cpp returns the prompt in parts (template text and user input); joined, it is the same
    // string as before, which the prompt cache compares against.
    try {
        inputs.use_jinja = true;
        const std::string prompt = common_chat_templates_apply(s->templates.get(), inputs).prompt.str();
        s->jinja = true;
        return prompt;
    } catch (const std::exception &e) {
        LOGw("Jinja chat template failed (%s); using the built-in template.", e.what());
        s->jinja = false;
        inputs.use_jinja = false;
        return common_chat_templates_apply(s->templates.get(), inputs).prompt.str();
    }
}

// How many leading tokens of [tokens] belong to the first [count] messages alone (0 if it can't be told).
// Renders them the way render_chat made the prompt; see prompt_prefix.h for templates that can't do that directly.
size_t template_prefix_tokens(Session *s, const std::vector<llama_token> &tokens, size_t count) {
    const bool user_next = count < s->messages.size() && s->messages[count].role == "user";
    const bool system_only = count == 1 && s->messages.front().role == "system";
    return prefix_before(tokens, user_next, system_only, [&](const std::string *extra) {
        common_chat_templates_inputs inputs;
        inputs.messages.assign(s->messages.begin(), s->messages.begin() + static_cast<long>(count));
        if (extra) {
            common_chat_msg user;
            user.role = "user";
            user.content = *extra;
            inputs.messages.push_back(user);
        }
        inputs.add_generation_prompt = false;
        inputs.enable_thinking = s->thinking;
        inputs.use_jinja = s->jinja;
        const std::string text = common_chat_templates_apply(s->templates.get(), inputs).prompt.str();
        return common_tokenize(s->ctx, text, true, true);
    });
}

// Remembers the state after the first [at] cached tokens. Only the part that can't be rewound is copied.
void save_checkpoint(Session *s, size_t at) {
    while (!s->checkpoints.empty() && s->checkpoints.back().n_tokens >= at) s->checkpoints.pop_back();
    Checkpoint point;
    point.n_tokens = at;
    point.data.resize(llama_state_seq_get_size_ext(s->ctx, 0, LLAMA_STATE_SEQ_FLAGS_PARTIAL_ONLY));
    if (point.data.empty()) return;
    const size_t got = llama_state_seq_get_data_ext(s->ctx, point.data.data(), point.data.size(), 0, LLAMA_STATE_SEQ_FLAGS_PARTIAL_ONLY);
    if (got == 0) return;
    point.data.resize(got);
    if (s->drafting) common_speculative_get_state(s->spec, 0, point.draft_state);
    if (s->checkpoints.size() >= MAX_CHECKPOINTS) s->checkpoints.erase(s->checkpoints.begin());
    LOGi("Checkpoint at %zu tokens (%.1f MB).", at, got / 1e6);
    s->checkpoints.push_back(std::move(point));
}

// Cuts the cache back to at most [n_keep] tokens using the newest checkpoint that fits. Returns the tokens kept;
// with no usable checkpoint the cache is emptied and 0 returned.
size_t rewind_to_checkpoint(Session *s, size_t n_keep) {
    llama_memory_t mem = llama_get_memory(s->ctx);
    while (!s->checkpoints.empty() && s->checkpoints.back().n_tokens > n_keep) s->checkpoints.pop_back();
    if (!s->checkpoints.empty()) {
        const Checkpoint &point = s->checkpoints.back();
        if (llama_state_seq_set_data_ext(s->ctx, point.data.data(), point.data.size(), 0, LLAMA_STATE_SEQ_FLAGS_PARTIAL_ONLY) > 0 &&
            llama_memory_seq_rm(mem, 0, static_cast<llama_pos>(point.n_tokens), -1)) {
            if (s->spec && !point.draft_state.empty()) common_speculative_set_state(s->spec, 0, point.draft_state);
            return point.n_tokens;
        }
        LOGw("Could not go back to the checkpoint at %zu tokens.", point.n_tokens);
    }
    llama_memory_clear(mem, false);
    s->checkpoints.clear();
    return 0;
}

// Keeps the newest few saved system-prompt caches of this model; each is a few MB to tens of MB.
void prune_prompt_caches(const std::string &base) {
    try {
        namespace fs = std::filesystem;
        const fs::path p(base);
        const std::string prefix = p.filename().string() + ".syscache.";
        std::vector<std::pair<fs::file_time_type, fs::path>> files;
        for (const auto &entry : fs::directory_iterator(p.parent_path())) {
            if (entry.path().filename().string().rfind(prefix, 0) == 0) files.emplace_back(entry.last_write_time(), entry.path());
        }
        std::sort(files.begin(), files.end(), [](const auto &a, const auto &b) { return a.first > b.first; });
        for (size_t i = 6; i < files.size(); i++) fs::remove(files[i].second);
    } catch (const std::exception &) {
    }
}

void finish_reply(Session *s) {
    s->reply += s->pending;
    s->pending.clear();
    common_chat_msg msg;
    msg.role = "assistant";
    msg.content = s->reply;
    s->messages.push_back(msg);
    s->generating = false;
    s->unshown.clear();
    s->has_next = false;
    if (s->drafted > 0) LOGi("MTP: %d of %d guesses were right.", s->accepted, s->drafted);
    s->drafted = s->accepted = 0;
}

jbyteArray to_bytes(JNIEnv *env, const std::string &text) {
    jbyteArray out = env->NewByteArray(static_cast<jsize>(text.size()));
    env->SetByteArrayRegion(out, 0, static_cast<jsize>(text.size()), reinterpret_cast<const jbyte *>(text.data()));
    return out;
}

Session *session(jlong handle) { return reinterpret_cast<Session *>(handle); }

// Some templates (Qwen3.5) end the prompt with "<think>", so the model's output starts mid-thought and
// only the closing tag shows up. Emitting the opening tag first lets the app show thinking as it streams.
bool prompt_opens_thinking(const std::string &prompt) {
    const size_t end = prompt.find_last_not_of(" \t\r\n");
    const std::string tag = "<think>";
    return end != std::string::npos && end + 1 >= tag.size() && prompt.compare(end + 1 - tag.size(), tag.size(), tag) == 0;
}

void start_reply(Session *s, int max_output, const std::string &prompt) {
    s->lead = prompt_opens_thinking(prompt) ? "<think>\n" : "";
    common_sampler_reset(s->sampler);
    s->reply.clear();
    s->pending.clear();
    s->generated = 0;
    s->max_output = max_output > 0 ? max_output : static_cast<int>(llama_n_ctx(s->ctx));
    s->generating = true;
    s->unshown.clear();
    s->has_next = false;
    s->drafted = s->accepted = 0;
    if (s->drafting) common_speculative_begin(s->spec, 0, s->cached);
}

// Decodes the newest sampled token together with the drafter's guesses for what follows, keeps the guesses the
// model agrees with and takes the rest out of the cache again. Fills s->unshown with at least one new token.
bool draft_step(Session *s) {
    const size_t pos = s->cached.size();
    const int room = static_cast<int>(llama_n_ctx(s->ctx)) - static_cast<int>(pos) - 2;
    const int n_max = std::min({MTP_DRAFT, room, s->max_output - s->generated - 1});
    llama_tokens draft;
    if (s->drafting && n_max > 0) {
        common_speculative_draft_params &params = common_speculative_get_draft_params(s->spec, 0);
        params.drafting = true;
        params.n_max = n_max;
        params.pos0 = static_cast<llama_pos>(pos);
        params.id_last = s->next;
        params.prompt = &s->cached;
        params.result = &draft;
        common_speculative_draft(s->spec);
        trim_draft(s, pos);  // the drafter's tentative entries
    }
    const llama_vocab *vocab = llama_model_get_vocab(s->model);
    // An end-of-reply token is left for the model itself to choose, so it never goes into the cache.
    draft.erase(std::find_if(draft.begin(), draft.end(), [vocab](llama_token t) { return llama_vocab_is_eog(vocab, t); }), draft.end());

    s->batch.clear();
    s->batch.add(s->next, static_cast<llama_pos>(pos), 0, true);
    for (size_t i = 0; i < draft.size(); i++) s->batch.add(draft[i], static_cast<llama_pos>(pos + 1 + i), 0, true);
    if (!decode_batch(s)) return false;
    const std::vector<llama_token> ids = common_sampler_sample_and_accept_n(s->sampler, s->ctx, draft);
    if (s->drafting) common_speculative_accept(s->spec, 0, static_cast<uint16_t>(ids.size() - 1));
    s->drafted += static_cast<int>(draft.size());
    s->accepted += static_cast<int>(ids.size()) - 1;

    // The cache keeps the token we started from and every agreed guess; the last of [ids] is not decoded yet.
    s->cached.push_back(s->next);
    s->cached.insert(s->cached.end(), ids.begin(), ids.end() - 1);
    if (ids.size() < draft.size() + 1) {
        if (!llama_memory_seq_rm(llama_get_memory(s->ctx), 0, static_cast<llama_pos>(s->cached.size()), -1)) {
            LOGe("Could not take wrong guesses out of the cache.");
            llama_memory_clear(llama_get_memory(s->ctx), false);
            s->checkpoints.clear();
            s->cached.clear();
            return false;
        }
        trim_draft(s, s->cached.size());
    }
    s->unshown.assign(ids.begin(), ids.end());
    s->next = ids.back();
    return true;
}

// Brings the cache to exactly the tokens returned so far, so more text can be added after them.
bool settle_cache(Session *s) {
    if (!s->has_next) return true;
    if (s->unshown.empty()) {
        s->batch.clear();
        s->batch.add(s->next, static_cast<llama_pos>(s->cached.size()), 0, false);
        if (!decode_batch(s)) return false;
        s->cached.push_back(s->next);
    } else if (s->unshown.size() > 1) {
        const size_t keep = s->cached.size() - (s->unshown.size() - 1);
        if (!llama_memory_seq_rm(llama_get_memory(s->ctx), 0, static_cast<llama_pos>(keep), -1)) return false;
        s->cached.resize(keep);
        trim_draft(s, keep);
    }
    s->unshown.clear();
    s->has_next = false;
    return true;
}

// A turn with photos: the chat is rendered with a media marker per photo, the photos are encoded
// by the vision model, and everything is evaluated from an empty cache. Afterwards the message keeps
// a "[photo]" note instead of the markers, so later turns re-render as plain text.
int send_with_images(Session *s, const std::string &text, const std::vector<std::string> &images, int max_output) {
    std::string markers;
    for (size_t i = 0; i < images.size(); i++) markers += mtmd_default_marker();
    common_chat_msg user;
    user.role = "user";
    user.content = markers + "\n" + text;
    s->messages.push_back(user);

    std::string prompt;
    try {
        prompt = render_chat(s);
    } catch (const std::exception &e) {
        LOGe("Chat template failed: %s", e.what());
        s->messages.pop_back();
        return SEND_TEMPLATE_FAILED;
    }

    std::vector<mtmd_bitmap *> bitmaps;
    for (const auto &path : images) {
        mtmd_bitmap *bmp = mtmd_helper_bitmap_init_from_file(s->mtmd, path.c_str(), false, mtmd_helper_init_opt_default()).bitmap;
        if (bmp) bitmaps.push_back(bmp);
        else LOGw("Could not read image %s", path.c_str());
    }
    auto free_bitmaps = [&]() { for (auto *b : bitmaps) mtmd_bitmap_free(b); };
    if (bitmaps.size() != images.size()) {
        free_bitmaps();
        s->messages.pop_back();
        return SEND_DECODE_FAILED;
    }

    mtmd_input_chunks *chunks = mtmd_input_chunks_init();
    mtmd_input_text input{prompt.c_str(), prompt.size(), true, true};
    const int32_t tok = mtmd_tokenize(s->mtmd, chunks, &input, const_cast<const mtmd_bitmap **>(bitmaps.data()), bitmaps.size());
    free_bitmaps();
    const int n_ctx = static_cast<int>(llama_n_ctx(s->ctx));
    if (tok != 0 || static_cast<int>(mtmd_helper_get_n_tokens(chunks)) >= n_ctx - 8) {
        mtmd_input_chunks_free(chunks);
        s->messages.pop_back();
        return tok != 0 ? SEND_DECODE_FAILED : SEND_CONTEXT_FULL;
    }

    llama_memory_t mem = llama_get_memory(s->ctx);
    llama_memory_clear(mem, false);
    s->checkpoints.clear();
    s->cached.clear();
    s->drafting = false;  // until the next turn that starts from an empty cache
    llama_pos new_n_past = 0;
    const int32_t res = mtmd_helper_eval_chunks(s->mtmd, s->ctx, chunks, 0, 0, BATCH_SIZE, true, &new_n_past);
    mtmd_input_chunks_free(chunks);
    if (res != 0) {
        LOGe("Image prompt eval failed (%d).", res);
        llama_memory_clear(mem, false);
        s->checkpoints.clear();
        s->messages.pop_back();
        return SEND_DECODE_FAILED;
    }
    // Positions continue from new_n_past; -1 never matches a real token, so the next text turn
    // re-processes the whole chat instead of reusing a prefix that contained image embeddings.
    s->cached.assign(static_cast<size_t>(new_n_past), -1);
    s->messages.back().content = std::string("[photo] ") + text;
    start_reply(s, max_output, prompt);
    return SEND_OK;
}

// ---- Device cluster: other phones and tablets lend their memory over llama.cpp's RPC backend ----
//
// The main device keeps the first layers and the output layer; workers hold the rest. Only a few
// KB of activations cross Wi-Fi per token, as long as the output layer (scores for every token in
// the vocabulary, ~600 KB) stays here, which the tensor override below makes sure of.

std::mutex g_cluster_mutex;
std::vector<std::string> g_cluster_endpoints;  // "127.0.0.1:<relay port>" per worker
std::vector<float> g_cluster_weights;          // a worker's share (its free memory)
float g_cluster_local_weight = 0.0f;           // this device's share
std::vector<std::string> g_registered_endpoints;
ggml_backend_reg_t g_rpc_reg = nullptr;

/** The RPC backend library (libggml-rpc.so), loaded on first use. */
ggml_backend_reg_t rpc_backend() {
    if (!g_rpc_reg) {
        g_rpc_reg = ggml_backend_load("libggml-rpc.so");
        if (!g_rpc_reg) LOGe("RPC backend could not be loaded.");
    }
    return g_rpc_reg;
}

/** The model's transformer block count from its GGUF header, or -1. */
int read_block_count(const char *model_path) {
    gguf_init_params params = {/* .no_alloc = */ true, /* .ctx = */ nullptr};
    gguf_context *gguf = gguf_init_from_file(model_path, params);
    if (!gguf) return -1;
    int count = -1;
    const int64_t arch_id = gguf_find_key(gguf, "general.architecture");
    if (arch_id >= 0) {
        const std::string key = std::string(gguf_get_val_str(gguf, arch_id)) + ".block_count";
        const int64_t id = gguf_find_key(gguf, key.c_str());
        if (id >= 0) {
            switch (gguf_get_kv_type(gguf, id)) {
                case GGUF_TYPE_UINT32: count = static_cast<int>(gguf_get_val_u32(gguf, id)); break;
                case GGUF_TYPE_INT32: count = gguf_get_val_i32(gguf, id); break;
                default: break;
            }
        }
    }
    gguf_free(gguf);
    return count;
}

struct ClusterPlan {
    std::vector<ggml_backend_dev_t> devices;  // null-terminated: this device's CPU is used implicitly
    std::vector<float> split;                 // llama_max_devices() entries
    int n_gpu_layers = 0;
    llama_model_tensor_buft_override overrides[2] = {};
    int local_layers = 0;
    int total_layers = 0;
};

/**
 * Registers every worker and decides where layers go: this device keeps the first ones (by its
 * share), workers get the rest by theirs. Returns an error message, or "" on success.
 * Workers must be reachable: llama.cpp aborts if one isn't, so Kotlin checks each one first.
 */
std::string plan_cluster(const char *model_path, ClusterPlan &plan) {
    std::lock_guard<std::mutex> lock(g_cluster_mutex);
    ggml_backend_reg_t rpc = rpc_backend();
    if (!rpc) return "This build can't use other devices (no RPC backend).";
    using add_server_fn = ggml_backend_reg_t (*)(const char *);
    auto add_server = reinterpret_cast<add_server_fn>(ggml_backend_reg_get_proc_address(rpc, "ggml_backend_rpc_add_server"));
    if (!add_server) return "The RPC backend is missing ggml_backend_rpc_add_server.";

    const int n_layer = read_block_count(model_path);
    if (n_layer <= 0) return "Couldn't read the model's layer count.";

    float remote_weight = 0.0f;
    std::vector<float> device_weights;
    for (size_t i = 0; i < g_cluster_endpoints.size(); i++) {
        const std::string &endpoint = g_cluster_endpoints[i];
        ggml_backend_reg_t reg = add_server(endpoint.c_str());
        if (!reg) return "Device " + endpoint + " offered no memory.";
        if (std::find(g_registered_endpoints.begin(), g_registered_endpoints.end(), endpoint) == g_registered_endpoints.end()) {
            ggml_backend_register(reg);
            g_registered_endpoints.push_back(endpoint);
        }
        const float w = std::max(g_cluster_weights[i], 0.01f);
        const size_t n_dev = ggml_backend_reg_dev_count(reg);
        for (size_t d = 0; d < n_dev; d++) {
            plan.devices.push_back(ggml_backend_reg_dev_get(reg, d));
            device_weights.push_back(w / static_cast<float>(n_dev));
        }
        remote_weight += w;
    }
    if (plan.devices.empty()) return "No devices to share with.";
    plan.devices.push_back(nullptr);

    plan.split.assign(llama_max_devices(), 0.0f);
    for (size_t d = 0; d < device_weights.size() && d < plan.split.size(); d++) plan.split[d] = device_weights[d];

    // llama.cpp offloads the *last* n_gpu_layers blocks (+1 for the output layer), so keeping
    // `local` blocks here means offloading the rest.
    const float local_weight = std::max(g_cluster_local_weight, 0.0f);
    int local = static_cast<int>(std::lround(static_cast<float>(n_layer) * local_weight / (local_weight + remote_weight)));
    local = std::clamp(local, 0, n_layer);
    plan.n_gpu_layers = n_layer + 1 - local;
    plan.local_layers = local;
    plan.total_layers = n_layer;

    // The output layer would otherwise go to the last worker and send ~600 KB back every token.
    ggml_backend_dev_t cpu = ggml_backend_dev_by_type(GGML_BACKEND_DEVICE_TYPE_CPU);
    if (cpu) {
        plan.overrides[0] = {"^(output|token_embd)\\.weight$", ggml_backend_dev_buffer_type(cpu)};
        plan.overrides[1] = {nullptr, nullptr};
    }
    LOGi("Cluster: %d of %d layers here, the rest on %zu device(s); output layer here.", local, n_layer, device_weights.size());
    return "";
}

std::string g_last_cluster_note;
std::string g_gpu_note;
std::string g_native_lib_dir;

constexpr uintmax_t HEXAGON_MAX_MODEL_BYTES = 2'700'000'000;
constexpr uint32_t HEXAGON_MAX_CONTEXT = 8192;

// The Snapdragon NPU, if this build carries its libraries (see app/build.gradle.kts) and the DSP starts; else null.
// The library is built without ggml's dynamic-backend entry point, so it is registered by its own function.
ggml_backend_dev_t hexagon_device() {
    static ggml_backend_dev_t device = nullptr;
    if (device) return device;
    static ggml_backend_reg_t reg = nullptr;
    if (!reg) {
        void *lib = dlopen("libggml-hexagon.so", RTLD_NOW | RTLD_LOCAL);
        if (!lib) {
            LOGw("No Hexagon library: %s", dlerror());
            return nullptr;
        }
        auto reg_fn = reinterpret_cast<ggml_backend_reg_t (*)()>(dlsym(lib, "ggml_backend_hexagon_reg"));
        if (!reg_fn) return nullptr;
        setenv("ADSP_LIBRARY_PATH", g_native_lib_dir.c_str(), 1);
        reg = reg_fn();
        if (reg) ggml_backend_register(reg);
    }
    if (!reg || ggml_backend_reg_dev_count(reg) == 0) return nullptr;
    ggml_backend_dev_t dev = ggml_backend_reg_dev_get(reg, 0);
    ggml_backend_t session = ggml_backend_dev_init(dev, nullptr);
    if (!session) return nullptr;
    ggml_backend_free(session);
    device = dev;
    return device;
}

/** A function from Mochu's patched RPC backend (see CMakeLists.txt), or null before it's loaded. */
void *rpc_symbol(const char *name) {
    void *lib = dlopen("libggml-rpc.so", RTLD_NOW | RTLD_NOLOAD);
    return lib ? dlsym(lib, name) : nullptr;
}

}  // namespace

/**
 * Memory copy speed in GB/s with [threads] threads: how fast this device can stream model weights,
 * which is what limits generation. Used to give faster devices more layers. Takes ~0.3 s.
 */
extern "C" JNIEXPORT jdouble JNICALL
Java_com_nikunj_gemmabuilder_LlamaCppNative_nativeMemBandwidth(JNIEnv *, jobject, jint threads) {
    const int n_threads = std::max(1, static_cast<int>(threads));
    const size_t per_thread = 32u * 1024 * 1024;
    std::vector<std::vector<char>> src(n_threads, std::vector<char>(per_thread, 1));
    std::vector<std::vector<char>> dst(n_threads, std::vector<char>(per_thread, 0));
    double best = 0.0;
    for (int rep = 0; rep < 3; rep++) {
        const auto start = std::chrono::steady_clock::now();
        std::vector<std::thread> workers;
        for (int t = 0; t < n_threads; t++) {
            workers.emplace_back([&, t] { std::memcpy(dst[t].data(), src[t].data(), per_thread); });
        }
        for (auto &w : workers) w.join();
        const double seconds = std::chrono::duration<double>(std::chrono::steady_clock::now() - start).count();
        // A copy reads and writes every byte.
        if (seconds > 0) best = std::max(best, 2.0 * per_thread * n_threads / seconds / 1e9);
    }
    return best;
}

/** The model's layer count from its GGUF header, or -1. */
extern "C" JNIEXPORT jint JNICALL
Java_com_nikunj_gemmabuilder_LlamaCppNative_nativeBlockCount(JNIEnv *env, jobject, jstring jpath) {
    const char *path = env->GetStringUTFChars(jpath, nullptr);
    const int count = read_block_count(path);
    env->ReleaseStringUTFChars(jpath, path);
    return count;
}

/** True once a device sharing the model has stopped answering; the model must then be reloaded. */
extern "C" JNIEXPORT jboolean JNICALL
Java_com_nikunj_gemmabuilder_LlamaCppNative_nativeClusterLost(JNIEnv *, jobject) {
    static auto lost = reinterpret_cast<bool (*)()>(rpc_symbol("ggml_backend_rpc_lost"));
    if (!lost) lost = reinterpret_cast<bool (*)()>(rpc_symbol("ggml_backend_rpc_lost"));
    return lost && lost();
}

/** Before a new load across devices: forget an earlier lost connection. */
extern "C" JNIEXPORT void JNICALL
Java_com_nikunj_gemmabuilder_LlamaCppNative_nativeClusterClearLost(JNIEnv *, jobject) {
    if (auto clear = reinterpret_cast<void (*)()>(rpc_symbol("ggml_backend_rpc_clear_lost"))) clear();
}

extern "C" JNIEXPORT void JNICALL
Java_com_nikunj_gemmabuilder_LlamaCppNative_nativeSetCluster(JNIEnv *env, jobject, jobjectArray jendpoints, jfloatArray jweights, jfloat local_weight) {
    std::lock_guard<std::mutex> lock(g_cluster_mutex);
    g_cluster_endpoints.clear();
    g_cluster_weights.clear();
    g_cluster_local_weight = local_weight;
    const jsize n = jendpoints ? env->GetArrayLength(jendpoints) : 0;
    jfloat *w = jweights ? env->GetFloatArrayElements(jweights, nullptr) : nullptr;
    const jsize n_w = jweights ? env->GetArrayLength(jweights) : 0;
    for (jsize i = 0; i < n; i++) {
        auto item = static_cast<jstring>(env->GetObjectArrayElement(jendpoints, i));
        const char *chars = env->GetStringUTFChars(item, nullptr);
        g_cluster_endpoints.emplace_back(chars);
        env->ReleaseStringUTFChars(item, chars);
        env->DeleteLocalRef(item);
        g_cluster_weights.push_back(i < n_w && w ? w[i] : 1.0f);
    }
    if (w) env->ReleaseFloatArrayElements(jweights, w, JNI_ABORT);
}

/** What the last load did about GPU acceleration ("GPU: Adreno (TM) 840", "GPU not available ...", or "" when off). */
extern "C" JNIEXPORT jstring JNICALL
Java_com_nikunj_gemmabuilder_LlamaCppNative_nativeGpuNote(JNIEnv *env, jobject) {
    return env->NewStringUTF(g_gpu_note.c_str());
}

/** "12 of 24 layers here, 12 on 1 device", after a load that used other devices; else "". */
extern "C" JNIEXPORT jstring JNICALL
Java_com_nikunj_gemmabuilder_LlamaCppNative_nativeClusterNote(JNIEnv *env, jobject) {
    return env->NewStringUTF(g_last_cluster_note.c_str());
}

/**
 * Worker: serves this device's CPU to a main device until the process ends (the server loop can't
 * be stopped, so the worker runs in its own process). Returns why it couldn't start.
 */
extern "C" JNIEXPORT jstring JNICALL
Java_com_nikunj_gemmabuilder_LlamaCppNative_nativeServe(JNIEnv *env, jobject, jstring jendpoint, jstring jcache_dir, jint n_threads) {
    ggml_backend_reg_t rpc = rpc_backend();
    if (!rpc) return env->NewStringUTF("This build can't share with other devices (no RPC backend).");
    using start_fn = void (*)(const char *, const char *, size_t, size_t, ggml_backend_dev_t *);
    auto start = reinterpret_cast<start_fn>(ggml_backend_reg_get_proc_address(rpc, "ggml_backend_rpc_start_server"));
    if (!start) return env->NewStringUTF("The RPC backend is missing ggml_backend_rpc_start_server.");
    ggml_backend_dev_t cpu = ggml_backend_dev_by_type(GGML_BACKEND_DEVICE_TYPE_CPU);
    if (!cpu) return env->NewStringUTF("No CPU backend.");
    const char *endpoint = env->GetStringUTFChars(jendpoint, nullptr);
    const char *cache_dir = env->GetStringUTFChars(jcache_dir, nullptr);
    LOGi("Sharing this device at %s with %d threads.", endpoint, n_threads);
    start(endpoint, cache_dir, static_cast<size_t>(std::max(1, n_threads)), 1, &cpu);
    env->ReleaseStringUTFChars(jendpoint, endpoint);
    env->ReleaseStringUTFChars(jcache_dir, cache_dir);
    return env->NewStringUTF("The sharing server stopped.");
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_nikunj_gemmabuilder_LlamaCppNative_nativeInitBackends(JNIEnv *env, jobject, jstring jnative_lib_dir) {
    llama_log_set(android_log_callback, nullptr);
    // ggml's default abort text goes to stderr, which Android drops; keep it in logcat.
    ggml_set_abort_callback([](const char *message) { __android_log_print(ANDROID_LOG_FATAL, "ondevice-llama", "ggml abort: %s", message); });
    const char *dir = env->GetStringUTFChars(jnative_lib_dir, nullptr);
    g_native_lib_dir = dir;
    const std::string variant = load_best_cpu_backend(dir);
    env->ReleaseStringUTFChars(jnative_lib_dir, dir);
    llama_backend_init();
    LOGi("llama.cpp CPU backend: %s", variant.c_str());
    return env->NewStringUTF(variant.c_str());
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_nikunj_gemmabuilder_LlamaCppNative_nativeLoad(JNIEnv *env, jobject, jstring jmodel_path, jint n_ctx, jint n_threads, jint kv_type, jint gpu_mode) {
    const char *path = env->GetStringUTFChars(jmodel_path, nullptr);
    llama_model_params model_params = llama_model_default_params();
    // No other devices unless the cluster below sets them: once a device has been registered,
    // llama.cpp would otherwise use it by default, even after it stopped sharing.
    static ggml_backend_dev_t no_devices[] = {nullptr};
    model_params.devices = no_devices;
    ClusterPlan plan;
    bool has_cluster = false;
    bool hexagon = false;
    g_last_cluster_note.clear();
    {
        bool want;
        {
            std::lock_guard<std::mutex> lock(g_cluster_mutex);
            want = !g_cluster_endpoints.empty();
        }
        if (want) {
            const std::string error = plan_cluster(path, plan);
            if (!error.empty()) {
                LOGe("%s", error.c_str());
                env->ReleaseStringUTFChars(jmodel_path, path);
                return 0;
            }
            has_cluster = true;
            model_params.devices = plan.devices.data();
            model_params.tensor_split = plan.split.data();
            model_params.n_gpu_layers = plan.n_gpu_layers;
            model_params.tensor_buft_overrides = plan.overrides;
            g_last_cluster_note = std::to_string(plan.local_layers) + " of " + std::to_string(plan.total_layers) +
                                  " layers here, " + std::to_string(plan.total_layers - plan.local_layers) + " on other devices";
        }
    }
    const std::string model_path = path;
    {
        // A model much bigger than the page cache is read from storage as the router picks experts, one blocking page
        // fault at a time (Ornith 35B-A3B on the S26: 0.7 tok/s). With the prefetch from patches/moe_resident.patch the
        // chosen experts are requested together (4 tok/s). A model that fits in RAM gains nothing, so it stays off there.
        std::error_code size_error;
        const auto file_bytes = std::filesystem::file_size(path, size_error);
        const double ram_bytes = (double) sysconf(_SC_PHYS_PAGES) * (double) sysconf(_SC_PAGESIZE);
        if (!size_error && !has_cluster && (double) file_bytes > 0.6 * ram_bytes) {
            setenv("LLAMA_MOE_PREFETCH", "2", 1);
        } else {
            unsetenv("LLAMA_MOE_PREFETCH");
        }
        // GPU acceleration (Settings): 0 off, 1 auto (OpenCL, Adreno), 2 Vulkan (experimental). Anything that goes wrong
        // (library missing, no such device, a model that must stream from storage) leaves the CPU path untouched.
        g_gpu_note.clear();
        if (gpu_mode == 3 && !has_cluster) {
            // Hexagon NPU (experimental). Loading a model bigger than the DSP can map most likely rebooted the S26, so
            // the size is checked first and anything doubtful stays on the CPU.
            ggml_backend_dev_t npu = nullptr;
            if (size_error || file_bytes > HEXAGON_MAX_MODEL_BYTES || (double) file_bytes > 0.35 * ram_bytes) {
                g_gpu_note = "Hexagon skipped: model is too big for the NPU, using CPU";
            } else if (!(npu = hexagon_device())) {
                g_gpu_note = "Hexagon not available, using CPU";
            } else {
                static ggml_backend_dev_t npu_devices[2];
                npu_devices[0] = npu;
                npu_devices[1] = nullptr;
                model_params.devices = npu_devices;
                model_params.n_gpu_layers = 999;
                hexagon = true;
                g_gpu_note = "NPU: Hexagon";
            }
            LOGi("%s", g_gpu_note.c_str());
        } else if (gpu_mode != 0 && !has_cluster) {
            if (!size_error && (double) file_bytes > 0.5 * ram_bytes) {
                g_gpu_note = "GPU skipped: model is too big for the GPU path";
            } else {
                const char *lib = gpu_mode == 2 ? "libggml-vulkan.so" : "libggml-opencl.so";
                ggml_backend_reg_t reg = ggml_backend_load(lib);
                ggml_backend_dev_t gpu = nullptr;
                if (reg) {
                    for (size_t d = 0; d < ggml_backend_reg_dev_count(reg); ++d) {
                        ggml_backend_dev_t dev = ggml_backend_reg_dev_get(reg, d);
                        // Phone GPUs that share memory with the CPU report as integrated (Vulkan on Mali does).
                        const auto type = ggml_backend_dev_type(dev);
                        if (type == GGML_BACKEND_DEVICE_TYPE_GPU || type == GGML_BACKEND_DEVICE_TYPE_IGPU) { gpu = dev; break; }
                    }
                }
                if (gpu) {
                    static ggml_backend_dev_t gpu_devices[2];
                    gpu_devices[0] = gpu;
                    gpu_devices[1] = nullptr;
                    model_params.devices = gpu_devices;
                    model_params.n_gpu_layers = 999;
                    g_gpu_note = std::string("GPU: ") + ggml_backend_dev_description(gpu);
                } else {
                    g_gpu_note = std::string("GPU not available (") + (reg ? "no device" : "backend missing") + "), using CPU";
                }
                LOGi("%s", g_gpu_note.c_str());
            }
        }
    }
    // MTP is used on the CPU only; it has not been tried with a GPU, the NPU or other devices. llama.cpp leaves a
    // file's MTP weights out unless asked, and creating the MTP context without them aborts.
    model_params.load_mtp = !has_cluster && !hexagon && g_gpu_note.rfind("GPU:", 0) != 0;
    llama_model *model = llama_model_load_from_file(path, model_params);
    env->ReleaseStringUTFChars(jmodel_path, path);
    // If the NPU can't take the model, load it again on the CPU.
    auto cpu_instead = [&]() -> jlong {
        const jlong handle = Java_com_nikunj_gemmabuilder_LlamaCppNative_nativeLoad(env, nullptr, jmodel_path, n_ctx, n_threads, kv_type, 0);
        g_gpu_note = "Hexagon could not run this model, using CPU";
        return handle;
    };
    if (!model) {
        LOGe("Could not load model.");
        return hexagon ? cpu_instead() : 0;
    }

    llama_context_params ctx_params = llama_context_default_params();
    const int trained = llama_model_n_ctx_train(model);
    ctx_params.n_ctx = trained > 0 ? std::min<int>(n_ctx, trained) : n_ctx;
    ctx_params.n_batch = BATCH_SIZE;
    ctx_params.n_ubatch = BATCH_SIZE;
    ctx_params.n_threads = n_threads;
    ctx_params.n_threads_batch = n_threads;
    // With other devices, don't copy their weights back here to read prompts: that crosses Wi-Fi.
    if (has_cluster) ctx_params.op_offload = false;
    // The DSP maps only a few GB: keep the context short and in F16 there.
    if (hexagon) ctx_params.n_ctx = std::min<uint32_t>(ctx_params.n_ctx, HEXAGON_MAX_CONTEXT);
    const int used_kv_type = hexagon ? 0 : kv_type;
    if (used_kv_type == 1 || used_kv_type == 2) {
        // A quantized V cache needs flash attention.
        const ggml_type type = used_kv_type == 1 ? GGML_TYPE_Q8_0 : GGML_TYPE_Q4_0;
        ctx_params.type_k = type;
        ctx_params.type_v = type;
        ctx_params.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_ENABLED;
    }
    g_kv_lines.clear();
    const bool mtp = model_params.load_mtp && llama_model_n_layer_nextn(model) > 0;
    if (mtp) {
        const auto limits = common_speculative_get_output_limits(BATCH_SIZE, 1, MTP_DRAFT);
        ctx_params.n_rs_seq = MTP_DRAFT;  // lets hybrid models (Qwen3.5) take wrong guesses back
        ctx_params.n_outputs_max = limits.total;
        ctx_params.n_outputs_max_per_seq = limits.per_seq;
    }
    llama_context *ctx = llama_init_from_model(model, ctx_params);
    if (!ctx) {
        LOGe("Could not create context (n_ctx=%d).", ctx_params.n_ctx);
        llama_model_free(model);
        return hexagon ? cpu_instead() : 0;
    }

    auto *s = new Session();
    s->model = model;
    s->ctx = ctx;
    // With other devices holding layers, a saved cache here would not cover their part. The NPU's saved caches are
    // not tested, so none are used there.
    if (!has_cluster && !hexagon) s->cache_base = model_path;
    s->kv_type = used_kv_type;
    // This runs a tiny decode and empties the cache again.
    const auto removal = common_context_can_seq_rm(ctx);
    s->needs_checkpoints = removal != COMMON_CONTEXT_SEQ_RM_TYPE_PART || llama_model_n_swa(model) > 0;
    // Wrong guesses have to come out of the cache again, which not every kind of model allows.
    if (mtp && (removal == COMMON_CONTEXT_SEQ_RM_TYPE_RS || !s->needs_checkpoints)) start_drafter(s, ctx_params);
    const unsigned ctx_cells = llama_n_ctx(ctx);
    for (const auto &[mib, cells] : g_kv_lines) {
        const auto bytes = static_cast<long long>(mib * 1024.0 * 1024.0);
        if (cells >= ctx_cells && cells > 0) s->kv_per_token += bytes / cells;
        else s->kv_fixed += bytes;
    }
    g_kv_lines.clear();
    s->batch = common_batch(ctx);
    try {
        s->templates = common_chat_templates_init(model, "");
    } catch (const std::exception &e) {
        LOGw("Model chat template unusable (%s); falling back to chatml.", e.what());
        try {
            s->templates = common_chat_templates_init(model, "chatml");
        } catch (const std::exception &e2) {
            LOGe("chatml template failed too: %s", e2.what());
            if (s->spec) common_speculative_free(s->spec);
            if (s->draft_ctx) llama_free(s->draft_ctx);
            llama_free(ctx);
            llama_model_free(model);
            delete s;
            return 0;
        }
    }

    common_params_sampling sparams;
    sparams.temp = 0.35f;
    sparams.top_k = 20;
    sparams.top_p = 0.9f;
    s->sampler = common_sampler_init(model, sparams);
    if (!s->sampler) {
        LOGe("Could not create sampler.");
        if (s->spec) common_speculative_free(s->spec);
        if (s->draft_ctx) llama_free(s->draft_ctx);
        llama_free(ctx);
        llama_model_free(model);
        delete s;
        return 0;
    }
    return reinterpret_cast<jlong>(s);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_nikunj_gemmabuilder_LlamaCppNative_nativeLoadVision(JNIEnv *env, jobject, jlong handle, jstring jmmproj_path, jint n_threads) {
    Session *s = session(handle);
    if (s->mtmd) return JNI_TRUE;
    const char *path = env->GetStringUTFChars(jmmproj_path, nullptr);
    mtmd_context_params params = mtmd_context_params_default();
    params.use_gpu = false;
    params.n_threads = n_threads;
    params.print_timings = false;
    params.warmup = false;
    params.media_marker = mtmd_default_marker();
    s->mtmd = mtmd_init_from_file(path, s->model, params);
    env->ReleaseStringUTFChars(jmmproj_path, path);
    if (s->mtmd && !mtmd_support_vision(s->mtmd)) {
        mtmd_free(s->mtmd);
        s->mtmd = nullptr;
    }
    if (!s->mtmd) LOGw("Vision projector could not be loaded.");
    return s->mtmd ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_nikunj_gemmabuilder_LlamaCppNative_nativeContextSize(JNIEnv *, jobject, jlong handle) {
    return static_cast<jint>(llama_n_ctx(session(handle)->ctx));
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_nikunj_gemmabuilder_LlamaCppNative_nativeDescribe(JNIEnv *env, jobject, jlong handle) {
    char desc[128];
    llama_model_desc(session(handle)->model, desc, sizeof(desc));
    return env->NewStringUTF((std::string(desc) + (session(handle)->spec ? " · MTP" : "")).c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_nikunj_gemmabuilder_LlamaCppNative_nativeStartChat(JNIEnv *env, jobject, jlong handle, jstring jsystem_prompt) {
    Session *s = session(handle);
    const char *text = env->GetStringUTFChars(jsystem_prompt, nullptr);
    s->messages.clear();
    common_chat_msg system;
    system.role = "system";
    system.content = text;
    s->messages.push_back(system);
    env->ReleaseStringUTFChars(jsystem_prompt, text);
    s->reply.clear();
    s->pending.clear();
    s->generating = false;
    // The KV cache is kept on purpose: the next turn reuses whatever prefix still matches.
}

extern "C" JNIEXPORT jint JNICALL
Java_com_nikunj_gemmabuilder_LlamaCppNative_nativeSendUser(JNIEnv *env, jobject, jlong handle, jstring juser_text, jint max_output, jboolean thinking, jobjectArray jimages) {
    Session *s = session(handle);
    s->thinking = thinking;
    const char *text = env->GetStringUTFChars(juser_text, nullptr);
    const std::string user_text = text;
    env->ReleaseStringUTFChars(juser_text, text);

    std::vector<std::string> images;
    const jsize n_images = jimages ? env->GetArrayLength(jimages) : 0;
    for (jsize i = 0; i < n_images; i++) {
        auto jpath = static_cast<jstring>(env->GetObjectArrayElement(jimages, i));
        const char *p = env->GetStringUTFChars(jpath, nullptr);
        images.emplace_back(p);
        env->ReleaseStringUTFChars(jpath, p);
        env->DeleteLocalRef(jpath);
    }
    if (!images.empty() && s->mtmd) return send_with_images(s, user_text, images, max_output);

    common_chat_msg user;
    user.role = "user";
    user.content = user_text;
    s->messages.push_back(user);

    std::string prompt;
    try {
        prompt = render_chat(s);
    } catch (const std::exception &e) {
        LOGe("Chat template failed: %s", e.what());
        s->messages.pop_back();
        return SEND_TEMPLATE_FAILED;
    }

    const std::vector<llama_token> tokens = common_tokenize(s->ctx, prompt, true, true);
    const int n_ctx = static_cast<int>(llama_n_ctx(s->ctx));
    if (tokens.empty() || static_cast<int>(tokens.size()) >= n_ctx - 8) {
        s->messages.pop_back();
        return SEND_CONTEXT_FULL;
    }

    size_t n_keep = 0;
    while (n_keep < s->cached.size() && n_keep < tokens.size() && s->cached[n_keep] == tokens[n_keep]) n_keep++;
    if (n_keep == tokens.size()) n_keep--;  // decode at least one token so there are logits to sample from

    llama_memory_t mem = llama_get_memory(s->ctx);
    if (s->needs_checkpoints && n_keep < s->cached.size()) {
        n_keep = rewind_to_checkpoint(s, n_keep);
    } else if (!llama_memory_seq_rm(mem, 0, static_cast<llama_pos>(n_keep), -1)) {
        // Some caches (recurrent / sliding-window) can't drop a partial range; start clean.
        llama_memory_clear(mem, false);
        n_keep = 0;
    }
    s->cached.resize(n_keep);
    if (s->spec) {
        if (n_keep == 0) s->drafting = true;
        trim_draft(s, n_keep);
    }
    LOGi("Prompt of %zu tokens: %zu already in the cache, %zu to read.", tokens.size(), n_keep, tokens.size() - n_keep);

    // Where to be able to come back to next time: just before this message and just after it.
    std::vector<size_t> marks;
    if (s->needs_checkpoints) {
        for (const size_t count : {s->messages.size() - 1, s->messages.size()}) {
            const size_t at = count > 0 ? template_prefix_tokens(s, tokens, count) : 0;
            if (at > 0 && at < tokens.size() && (marks.empty() || at > marks.back())) marks.push_back(at);
        }
    }

    // A fresh chat starts with the same system prompt every time. Its cache is kept on disk, so the
    // prompt is read once rather than at the start of every chat (slow on big models).
    size_t sys_len = 0;
    std::string sys_file;
    if (n_keep == 0 && !s->cache_base.empty() && !s->messages.empty() && s->messages.front().role == "system") {
        sys_len = template_prefix_tokens(s, tokens, 1);
        if (sys_len >= MIN_SYSTEM_PREFIX && sys_len < tokens.size()) {
            uint64_t h = 1469598103934665603ULL;
            auto mix = [&h](uint64_t v) { h = (h ^ v) * 1099511628211ULL; };
            mix(static_cast<uint64_t>(n_ctx));
            mix(static_cast<uint64_t>(s->kv_type));
            if (s->spec) mix(0x6d7470);  // saved with a second file for the drafter
            std::error_code ec;
            mix(static_cast<uint64_t>(std::filesystem::file_size(s->cache_base, ec)));
            for (size_t k = 0; k < sys_len; k++) mix(static_cast<uint64_t>(tokens[k]));
            char hex[20];
            snprintf(hex, sizeof(hex), "%016llx", static_cast<unsigned long long>(h));
            sys_file = s->cache_base + ".syscache." + hex;
            if (std::filesystem::exists(sys_file, ec)) {
                std::vector<llama_token> saved(sys_len);
                size_t n_saved = 0;
                const size_t got = llama_state_seq_load_file(s->ctx, sys_file.c_str(), 0, saved.data(), saved.size(), &n_saved);
                bool usable = got > 0 && n_saved == sys_len && std::equal(saved.begin(), saved.end(), tokens.begin());
                if (usable && s->drafting) {
                    const std::string draft_file = sys_file + ".mtp";
                    size_t n_draft_saved = 0;
                    usable = std::filesystem::exists(draft_file, ec) &&
                             llama_state_seq_load_file(s->draft_ctx, draft_file.c_str(), 0, saved.data(), saved.size(), &n_draft_saved) > 0 &&
                             n_draft_saved == sys_len;
                }
                if (usable) {
                    s->cached.assign(tokens.begin(), tokens.begin() + static_cast<long>(sys_len));
                    n_keep = sys_len;
                    LOGi("Loaded the saved system prompt cache (%zu tokens).", sys_len);
                    sys_file.clear();  // already saved
                } else {
                    LOGw("Saved system prompt cache could not be used; reading it again.");
                    llama_memory_clear(mem, false);
                    s->checkpoints.clear();
                    s->cached.clear();
                    trim_draft(s, 0);
                    std::filesystem::remove(sys_file, ec);
                }
            }
        } else {
            sys_len = 0;
        }
    }

    s->prefill_done = 0;
    s->prefill_total = static_cast<int>(tokens.size() - n_keep);
    for (const size_t at : marks) {
        if (at == n_keep) save_checkpoint(s, at);
    }
    for (size_t i = n_keep, next = 0; i < tokens.size(); i = next) {
        size_t end = std::min(tokens.size(), i + PREFILL_CHUNK);
        if (!sys_file.empty() && i < sys_len) end = std::min(end, sys_len);  // stop where the system prompt ends, to save it
        for (const size_t at : marks) {
            if (at > i) end = std::min(end, at);
        }
        next = end;  // the next piece starts where this one ended
        s->batch.clear();
        for (size_t j = i; j < end; j++) {
            s->batch.add(tokens[j], static_cast<llama_pos>(j), 0, j == tokens.size() - 1);
        }
        if (!decode_batch(s)) {
            LOGe("Prompt decode failed at token %zu.", i);
            llama_memory_clear(mem, false);
            s->cached.clear();
            s->checkpoints.clear();
            s->messages.pop_back();
            s->prefill_total = 0;
            return SEND_DECODE_FAILED;
        }
        s->cached.insert(s->cached.end(), tokens.begin() + static_cast<long>(i), tokens.begin() + static_cast<long>(end));
        s->prefill_done = static_cast<int>(end - n_keep);
        if (std::find(marks.begin(), marks.end(), end) != marks.end()) save_checkpoint(s, end);
        if (!sys_file.empty() && end == sys_len) {
            if (llama_state_seq_save_file(s->ctx, sys_file.c_str(), 0, tokens.data(), sys_len) > 0 &&
                (!s->drafting || llama_state_seq_save_file(s->draft_ctx, (sys_file + ".mtp").c_str(), 0, tokens.data(), sys_len) > 0)) {
                LOGi("Saved the system prompt cache (%zu tokens).", sys_len);
                prune_prompt_caches(s->cache_base);
            }
        }
    }
    s->prefill_total = 0;

    start_reply(s, max_output, prompt);
    return SEND_OK;
}

// {tokens read, tokens to read} for the prompt being processed; {0, 0} when none is.
extern "C" JNIEXPORT jintArray JNICALL
Java_com_nikunj_gemmabuilder_LlamaCppNative_nativePrefillProgress(JNIEnv *env, jobject, jlong handle) {
    Session *s = session(handle);
    const jint values[2] = {s->prefill_done.load(), s->prefill_total.load()};
    jintArray out = env->NewIntArray(2);
    env->SetIntArrayRegion(out, 0, 2, values);
    return out;
}

// Returns the next chunk of UTF-8 text (possibly empty), or null when the reply is finished.
extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_nikunj_gemmabuilder_LlamaCppNative_nativeNextToken(JNIEnv *env, jobject, jlong handle) {
    Session *s = session(handle);
    if (!s->generating) return nullptr;
    if (!s->lead.empty()) {
        const std::string lead = s->lead;
        s->lead.clear();
        return to_bytes(env, lead);
    }

    const int n_ctx = static_cast<int>(llama_n_ctx(s->ctx));
    if (s->generated >= s->max_output || (s->unshown.empty() && static_cast<int>(s->cached.size()) >= n_ctx - 1)) {
        finish_reply(s);
        return nullptr;
    }

    llama_token id;
    if (!s->unshown.empty()) {
        id = s->unshown.front();
        s->unshown.pop_front();
    } else if (s->has_next) {
        // MTP: read the last token along with some guesses, which usually yields more than one new token.
        if (!draft_step(s)) {
            LOGe("Token decode failed.");
            finish_reply(s);
            return nullptr;
        }
        id = s->unshown.front();
        s->unshown.pop_front();
    } else {
        id = common_sampler_sample(s->sampler, s->ctx, -1);
        common_sampler_accept(s->sampler, id, true);
        if (s->drafting) {
            s->next = id;
            s->has_next = true;
        }
    }
    if (llama_vocab_is_eog(llama_model_get_vocab(s->model), id)) {
        finish_reply(s);
        return nullptr;
    }

    if (!s->has_next) {
        s->batch.clear();
        s->batch.add(id, static_cast<llama_pos>(s->cached.size()), 0, true);
        if (!decode_batch(s)) {
            LOGe("Token decode failed.");
            finish_reply(s);
            return nullptr;
        }
        s->cached.push_back(id);
    }
    s->generated++;

    s->pending += common_token_to_piece(s->ctx, id);
    const size_t ready = complete_utf8_prefix(s->pending);
    const std::string out = s->pending.substr(0, ready);
    s->pending.erase(0, ready);
    s->reply += out;
    return to_bytes(env, out);
}

extern "C" JNIEXPORT jlongArray JNICALL
Java_com_nikunj_gemmabuilder_LlamaCppNative_nativeKvBytes(JNIEnv *env, jobject, jlong handle) {
    Session *s = session(handle);
    const jlong values[2] = {s->kv_per_token, s->kv_fixed};
    jlongArray out = env->NewLongArray(2);
    env->SetLongArrayRegion(out, 0, 2, values);
    return out;
}

// Feeds text into the reply as though the model had written it, e.g. "</think>" when thinking runs
// past its budget, so the next sampled token continues from there.
extern "C" JNIEXPORT jboolean JNICALL
Java_com_nikunj_gemmabuilder_LlamaCppNative_nativeInject(JNIEnv *env, jobject, jlong handle, jstring jtext) {
    Session *s = session(handle);
    if (!s->generating) return JNI_FALSE;
    const char *chars = env->GetStringUTFChars(jtext, nullptr);
    const std::string text = chars;
    env->ReleaseStringUTFChars(jtext, chars);
    const std::vector<llama_token> tokens = common_tokenize(s->ctx, text, false, true);
    const int n_ctx = static_cast<int>(llama_n_ctx(s->ctx));
    if (tokens.empty() || static_cast<int>(s->cached.size() + tokens.size()) >= n_ctx - 2) return JNI_FALSE;
    if (!settle_cache(s)) return JNI_FALSE;
    s->batch.clear();
    for (size_t i = 0; i < tokens.size(); i++) {
        s->batch.add(tokens[i], static_cast<llama_pos>(s->cached.size() + i), 0, i == tokens.size() - 1);
    }
    if (!decode_batch(s)) return JNI_FALSE;
    for (const auto t : tokens) {
        common_sampler_accept(s->sampler, t, true);
        s->cached.push_back(t);
    }
    s->reply += s->pending + text;
    s->pending.clear();
    s->generated += static_cast<int>(tokens.size());
    return JNI_TRUE;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_nikunj_gemmabuilder_LlamaCppNative_nativeTokenCount(JNIEnv *, jobject, jlong handle) {
    return static_cast<jint>(session(handle)->cached.size());
}

extern "C" JNIEXPORT void JNICALL
Java_com_nikunj_gemmabuilder_LlamaCppNative_nativeFree(JNIEnv *, jobject, jlong handle) {
    Session *s = session(handle);
    if (!s) return;
    common_sampler_free(s->sampler);
    if (s->mtmd) mtmd_free(s->mtmd);
    s->templates.reset();
    s->batch = common_batch();
    if (s->spec) common_speculative_free(s->spec);
    if (s->draft_ctx) llama_free(s->draft_ctx);
    llama_free(s->ctx);
    llama_model_free(s->model);
    delete s;
}
