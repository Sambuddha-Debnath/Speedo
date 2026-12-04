// JNI bridge between Speedo (Kotlin) and llama.cpp. One model, one context, one sequence.
// The prompt's tokens stay in the KV cache between calls, so a long fixed system prompt is
// processed once and later questions only pay for their own new tokens.
#include <jni.h>
#include <atomic>
#include <string>
#include <vector>
#include "llama.h"

#ifdef __ANDROID__
#include <android/log.h>
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "SpeedoLLM", __VA_ARGS__)
#else
#include <cstdio>
#define LOGI(...) (fprintf(stderr, __VA_ARGS__), fputc('\n', stderr))
#endif

namespace {

struct Engine {
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
    const llama_vocab *vocab = nullptr;
    std::vector<llama_token> cached; // tokens currently in the KV cache (sequence 0)
    std::atomic<bool> stop{false};
    int n_batch = 512;
};

std::vector<llama_token> tokenize(const llama_vocab *vocab, const std::string &text, bool add_special) {
    int n = -llama_tokenize(vocab, text.c_str(), (int32_t) text.size(), nullptr, 0, add_special, true);
    if (n <= 0) return {};
    std::vector<llama_token> out(n);
    int got = llama_tokenize(vocab, text.c_str(), (int32_t) text.size(), out.data(), n, add_special, true);
    if (got < 0) return {};
    out.resize(got);
    return out;
}

std::string piece(const llama_vocab *vocab, llama_token t) {
    char buf[256];
    int n = llama_token_to_piece(vocab, t, buf, sizeof(buf), 0, false);
    if (n < 0) {
        std::string big(-n, '\0');
        n = llama_token_to_piece(vocab, t, big.data(), (int32_t) big.size(), 0, false);
        return n > 0 ? big.substr(0, n) : std::string();
    }
    return std::string(buf, n);
}

std::string jstr(JNIEnv *env, jstring s) {
    if (!s) return {};
    const char *c = env->GetStringUTFChars(s, nullptr);
    std::string out(c ? c : "");
    if (c) env->ReleaseStringUTFChars(s, c);
    return out;
}

jbyteArray bytes(JNIEnv *env, const std::string &s) {
    jbyteArray a = env->NewByteArray((jsize) s.size());
    env->SetByteArrayRegion(a, 0, (jsize) s.size(), reinterpret_cast<const jbyte *>(s.data()));
    return a;
}

// Decodes tokens [from, end) of `toks` in batches. Returns false on failure.
bool feed(Engine *e, std::vector<llama_token> &toks, size_t from) {
    for (size_t i = from; i < toks.size(); i += e->n_batch) {
        int n = (int) std::min<size_t>(e->n_batch, toks.size() - i);
        if (llama_decode(e->ctx, llama_batch_get_one(toks.data() + i, n)) != 0) return false;
        if (e->stop.load()) return false;
    }
    return true;
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_speedo_llm_Llama_nativeLoad(JNIEnv *env, jclass, jstring path, jint n_ctx, jint n_threads) {
    llama_backend_init();
    auto mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    std::string p = jstr(env, path);
    llama_model *model = llama_model_load_from_file(p.c_str(), mp);
    if (!model) { LOGI("load failed: %s", p.c_str()); return 0; }
    auto cp = llama_context_default_params();
    cp.n_ctx = (uint32_t) n_ctx;
    cp.n_batch = 512;
    cp.n_ubatch = 512;
    cp.n_threads = n_threads;
    cp.n_threads_batch = n_threads;
    llama_context *ctx = llama_init_from_model(model, cp);
    if (!ctx) { llama_model_free(model); LOGI("context failed"); return 0; }
    auto *e = new Engine();
    e->model = model;
    e->ctx = ctx;
    e->vocab = llama_model_get_vocab(model);
    e->n_batch = (int) cp.n_batch;
    return reinterpret_cast<jlong>(e);
}

JNIEXPORT void JNICALL
Java_com_speedo_llm_Llama_nativeFree(JNIEnv *, jclass, jlong h) {
    auto *e = reinterpret_cast<Engine *>(h);
    if (!e) return;
    llama_free(e->ctx);
    llama_model_free(e->model);
    delete e;
}

JNIEXPORT void JNICALL
Java_com_speedo_llm_Llama_nativeStop(JNIEnv *, jclass, jlong h) {
    auto *e = reinterpret_cast<Engine *>(h);
    if (e) e->stop.store(true);
}

/** The model's own chat template applied to role/content pairs, or null if it has none we know. */
JNIEXPORT jbyteArray JNICALL
Java_com_speedo_llm_Llama_nativeFormat(JNIEnv *env, jclass, jlong h, jobjectArray roles, jobjectArray contents, jboolean add_assistant) {
    auto *e = reinterpret_cast<Engine *>(h);
    if (!e) return nullptr;
    const char *tmpl = llama_model_chat_template(e->model, nullptr);
    if (!tmpl) return nullptr;
    jsize n = env->GetArrayLength(roles);
    std::vector<std::string> r(n), c(n);
    std::vector<llama_chat_message> msgs(n);
    size_t total = 0;
    for (jsize i = 0; i < n; i++) {
        r[i] = jstr(env, (jstring) env->GetObjectArrayElement(roles, i));
        c[i] = jstr(env, (jstring) env->GetObjectArrayElement(contents, i));
        total += c[i].size() + 64;
    }
    for (jsize i = 0; i < n; i++) msgs[i] = {r[i].c_str(), c[i].c_str()};
    std::vector<char> buf(total * 2 + 1024);
    int len = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), add_assistant, buf.data(), (int32_t) buf.size());
    if (len < 0) return nullptr;
    if ((size_t) len > buf.size()) {
        buf.resize(len + 1);
        len = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), add_assistant, buf.data(), (int32_t) buf.size());
        if (len < 0) return nullptr;
    }
    return bytes(env, std::string(buf.data(), len));
}

/**
 * Continues from [prompt] (the whole formatted conversation). Reuses whatever prefix of it is
 * already in the KV cache. [grammar] (GBNF, may be null) constrains the answer. [listener]'s
 * onText(byte[]) gets the answer so far after each token and returns false to stop.
 */
JNIEXPORT jbyteArray JNICALL
Java_com_speedo_llm_Llama_nativeGenerate(JNIEnv *env, jclass, jlong h, jstring prompt, jint max_tokens,
                                         jfloat temperature, jstring grammar, jobject listener) {
    auto *e = reinterpret_cast<Engine *>(h);
    if (!e) return nullptr;
    e->stop.store(false);
    std::string text = jstr(env, prompt);
    // Only add BOS when the template doesn't already start with it.
    std::vector<llama_token> toks = tokenize(e->vocab, text, true);
    if (toks.empty()) return nullptr;
    int n_ctx = (int) llama_n_ctx(e->ctx);
    if ((int) toks.size() + max_tokens > n_ctx) {
        LOGI("prompt too long: %d tokens", (int) toks.size());
        return nullptr;
    }

    // Keep the longest shared prefix; at least one token must be decoded fresh to get logits.
    size_t keep = 0;
    while (keep < e->cached.size() && keep < toks.size() && e->cached[keep] == toks[keep]) keep++;
    if (keep == toks.size()) keep--;
    llama_memory_t mem = llama_get_memory(e->ctx);
    if (!llama_memory_seq_rm(mem, 0, (llama_pos) keep, -1)) {
        llama_memory_clear(mem, true);
        keep = 0;
    }
    e->cached.assign(toks.begin(), toks.begin() + keep);
    if (!feed(e, toks, keep)) { e->cached.clear(); llama_memory_clear(mem, true); return nullptr; }
    e->cached = toks;

    auto sp = llama_sampler_chain_default_params();
    llama_sampler *chain = llama_sampler_chain_init(sp);
    std::string g = jstr(env, grammar);
    if (!g.empty()) {
        llama_sampler *gs = llama_sampler_init_grammar(e->vocab, g.c_str(), "root");
        if (gs) llama_sampler_chain_add(chain, gs);
        else LOGI("grammar did not parse");
    }
    if (temperature <= 0.01f) {
        llama_sampler_chain_add(chain, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(chain, llama_sampler_init_top_k(40));
        llama_sampler_chain_add(chain, llama_sampler_init_top_p(0.9f, 1));
        llama_sampler_chain_add(chain, llama_sampler_init_temp(temperature));
        llama_sampler_chain_add(chain, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    }

    jclass cls = listener ? env->GetObjectClass(listener) : nullptr;
    jmethodID on_text = cls ? env->GetMethodID(cls, "onText", "([B)Z") : nullptr;

    std::string out;
    for (int i = 0; i < max_tokens && !e->stop.load(); i++) {
        llama_token t = llama_sampler_sample(chain, e->ctx, -1);
        if (llama_vocab_is_eog(e->vocab, t)) break;
        out += piece(e->vocab, t);
        llama_token one = t;
        if (llama_decode(e->ctx, llama_batch_get_one(&one, 1)) != 0) { LOGI("decode failed"); break; }
        e->cached.push_back(t);
        if (on_text) {
            jbyteArray a = bytes(env, out);
            jboolean go = env->CallBooleanMethod(listener, on_text, a);
            env->DeleteLocalRef(a);
            if (!go) break;
        }
    }
    llama_sampler_free(chain);
    // Every token in `cached` has been decoded, so the KV cache matches it.
    return bytes(env, out);
}

JNIEXPORT jint JNICALL
Java_com_speedo_llm_Llama_nativeCountTokens(JNIEnv *env, jclass, jlong h, jstring text) {
    auto *e = reinterpret_cast<Engine *>(h);
    if (!e) return -1;
    return (jint) tokenize(e->vocab, jstr(env, text), false).size();
}

} // extern "C"
