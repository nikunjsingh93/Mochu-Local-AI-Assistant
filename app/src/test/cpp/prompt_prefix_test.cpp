// Tests for app/src/main/cpp/prompt_prefix.h, run on the build computer with tools/test-native.bat.
// The templates here are small stand-ins for the ways real chat templates behave; a "token" is one character.

#include <cstdio>
#include <stdexcept>
#include <string>
#include <utility>
#include <vector>

#include "prompt_prefix.h"

namespace {

using Chat = std::vector<std::pair<std::string, std::string>>;  // {role, content}
using Tokens = std::vector<char>;

enum Style {
    PLAIN,         // renders any list of messages (Qwen3.5 MTP file, most others)
    NEEDS_USER,    // refuses without a user message (regular Qwen3.5 file)
    MERGES,        // puts the system prompt inside the first user message (Gemma)
    NEVER,         // can't be rendered at all
};

Tokens apply(Style style, const Chat &chat, bool generation_prompt) {
    if (style == NEVER) throw std::runtime_error("broken template");
    bool has_user = false;
    for (const auto &m : chat) has_user = has_user || m.first == "user";
    if (style == NEEDS_USER && !has_user) throw std::runtime_error("No user query found in messages.");
    std::string out = "<s>", held;
    for (const auto &m : chat) {
        if (style == MERGES && m.first == "system") {
            held = m.second + "\n\n";
            continue;
        }
        out += "<" + m.first + ">" + held + m.second + "</>";
        held.clear();
    }
    if (generation_prompt) out += "<assistant>";
    return Tokens(out.begin(), out.end());
}

// Mirrors template_prefix_tokens in llama_bridge.cpp.
size_t boundary(Style style, const Chat &chat, size_t count) {
    // A throwing style still has a prompt here: the one its plain form would make.
    const Tokens prompt = apply(style == MERGES ? MERGES : PLAIN, chat, true);
    const bool user_next = count < chat.size() && chat[count].first == "user";
    const bool system_only = count == 1 && chat.front().first == "system";
    return prefix_before(prompt, user_next, system_only, [&](const std::string *extra) {
        Chat part(chat.begin(), chat.begin() + static_cast<long>(count));
        if (extra) part.emplace_back("user", *extra);
        return apply(style, part, false);
    });
}

int failures = 0;

void check(const char *what, size_t got, size_t want) {
    if (got == want) return;
    std::printf("FAIL %s: got %zu, expected %zu\n", what, got, want);
    failures++;
}

}  // namespace

int main() {
    const std::string system = "You are a helpful assistant that answers briefly.";
    const Chat first = {{"system", system}, {"user", "Why is the sky blue?"}};
    const size_t system_turn = std::string("<s><system>" + system + "</>").size();
    const size_t user_opening = std::string("<user>").size();

    check("a template that renders the system prompt alone", boundary(PLAIN, first, 1), system_turn);
    check("a template that needs a user message", boundary(NEEDS_USER, first, 1), system_turn + user_opening);
    check("a template that merges the system prompt into the user turn", boundary(MERGES, first, 1),
          std::string("<s><user>" + system + "\n\n").size());
    check("a template that can't be rendered", boundary(NEVER, first, 1), 0);

    // The place must not depend on what the user wrote, even text that starts like a stand-in message.
    for (const char *text : {"A", "7 times 8?", "", "Another question"}) {
        const Chat chat = {{"system", system}, {"user", text}};
        check("same place whatever the user says (needs user)", boundary(NEEDS_USER, chat, 1), system_turn + user_opening);
        check("same place whatever the user says (merged)", boundary(MERGES, chat, 1),
              std::string("<s><user>" + system + "\n\n").size());
    }

    // Later turns: the messages before the new one render fine, so no stand-in is used.
    const Chat later = {{"system", system}, {"user", "Hi"}, {"assistant", "Hello"}, {"user", "More"}};
    const size_t before_new = apply(NEEDS_USER, Chat(later.begin(), later.begin() + 3), false).size();
    check("before a later message", boundary(NEEDS_USER, later, 3), before_new);
    check("after the last message", boundary(NEEDS_USER, later, 4), apply(NEEDS_USER, later, false).size());

    // A short system prompt that renders on its own is not mistaken for a longer one by a throwing template.
    const Chat brief = {{"system", "Be brief."}, {"user", "Hi"}};
    check("a short system prompt", boundary(NEEDS_USER, brief, 1), std::string("<s><system>Be brief.</><user>").size());

    // No user message after the cut: nothing to stand in for.
    check("nothing to render and no user after the cut", boundary(NEEDS_USER, {{"system", system}}, 1), 0);

    if (failures == 0) std::printf("prompt_prefix: all tests passed\n");
    return failures == 0 ? 0 : 1;
}
