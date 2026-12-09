// JNI for the host test's fake voice server: libdave's test ExternalSender plays the
// part of Discord's voice gateway in the MLS group (external proposals, commit split).
#include <jni.h>
#include <memory>
#include <vector>
#include <dave/dave.h>
#include "external_sender.h"

using discord::dave::test::ExternalSender;

static jbyteArray toJava(JNIEnv* env, const std::vector<uint8_t>& v) {
    jbyteArray a = env->NewByteArray((jsize) v.size());
    if (!v.empty()) env->SetByteArrayRegion(a, 0, (jsize) v.size(), (const jbyte*) v.data());
    return a;
}
static std::vector<uint8_t> fromJava(JNIEnv* env, jbyteArray a) {
    std::vector<uint8_t> v(env->GetArrayLength(a));
    if (!v.empty()) env->GetByteArrayRegion(a, 0, (jsize) v.size(), (jbyte*) v.data());
    return v;
}
#define S(h) reinterpret_cast<ExternalSender*>(h)
#define JNI(ret, name) extern "C" JNIEXPORT ret JNICALL Java_com_fivecord_voice_TestServer_##name

JNI(jlong, create)(JNIEnv*, jclass, jlong groupId) {
    return reinterpret_cast<jlong>(new ExternalSender(daveMaxSupportedProtocolVersion(), (uint64_t) groupId));
}
JNI(void, destroy)(JNIEnv*, jclass, jlong h) { delete S(h); }
JNI(jbyteArray, externalSender)(JNIEnv* env, jclass, jlong h) {
    return toJava(env, S(h)->GetMarshalledExternalSender());
}
JNI(jbyteArray, proposeAdd)(JNIEnv* env, jclass, jlong h, jint epoch, jbyteArray kp) {
    return toJava(env, S(h)->ProposeAdd((uint32_t) epoch, fromJava(env, kp)));
}
JNI(jobjectArray, splitCommitWelcome)(JNIEnv* env, jclass, jlong h, jbyteArray cw) {
    auto parts = S(h)->SplitCommitWelcome(fromJava(env, cw));
    jobjectArray r = env->NewObjectArray(2, env->FindClass("[B"), nullptr);
    env->SetObjectArrayElement(r, 0, toJava(env, parts.first));
    env->SetObjectArrayElement(r, 1, toJava(env, parts.second));
    return r;
}
