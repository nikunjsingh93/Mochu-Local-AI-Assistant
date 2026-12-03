// Finding where the first messages of a chat end inside its prompt, through the model's own chat template.
// llama_bridge.cpp saves the system prompt's cache and takes checkpoints at those places.
// Plain C++ with no llama.cpp types, so it can be tested on the build computer (tools/test-native.bat).

#pragma once

#include <algorithm>
#include <cstddef>
#include <exception>
#include <string>
#include <vector>

// A shorter system prompt is not worth saving, and a shorter result means the template did not render it.
constexpr size_t MIN_SYSTEM_PREFIX = 24;

// How many leading items [a] and [b] share, looking at no more than [limit] of them.
template <typename T>
size_t shared_length(const std::vector<T> &a, const std::vector<T> &b, size_t limit = static_cast<size_t>(-1)) {
    const size_t end = std::min({a.size(), b.size(), limit});
    size_t n = 0;
    while (n < end && a[n] == b[n]) n++;
    return n;
}

// How many leading tokens of [prompt] belong to the messages before a cut (0 if it can't be told).
//
// [render](extra) returns the tokens of the template applied to just those messages, followed by one more user
// message saying *extra unless extra is null. It may throw. [user_next] says the prompt has a user message right
// after the cut; [system_only] that the only message before it is the system prompt.
//
// Usually the messages render on their own. Some templates refuse to without a user message (Qwen3.5: "No user
// query found in messages"), and some put the system prompt inside the first user message, so on its own it renders
// to next to nothing (Gemma). Then two stand-in user messages are rendered: what they share is what comes before the
// user's words, whatever they are. That includes the opening of the user turn, which every chat has.
template <typename Token, typename Render>
size_t prefix_before(const std::vector<Token> &prompt, bool user_next, bool system_only, const Render &render) {
    size_t alone = 0;
    bool rendered = false;
    try {
        alone = shared_length(render(static_cast<const std::string *>(nullptr)), prompt);
        rendered = true;
    } catch (const std::exception &) {
    }
    if (!user_next || (rendered && !(system_only && alone < MIN_SYSTEM_PREFIX))) return alone;
    try {
        // A letter and a digit: no tokenizer starts both with the same token.
        const std::string one = "A", other = "7";
        const std::vector<Token> a = render(&one);
        const std::vector<Token> b = render(&other);
        return std::max(alone, shared_length(a, prompt, shared_length(a, b)));
    } catch (const std::exception &) {
        return alone;
    }
}
