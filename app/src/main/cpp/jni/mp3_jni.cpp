// MP3 encoding for special downloads (see Mp3Exporter on the Kotlin side).
// The platform ships MP3 decoders everywhere and an encoder almost
// nowhere, so LAME does the encoding: interleaved 16-bit PCM in, MP3
// frames out, at the caller's constant bitrate. Tagging is not LAME's
// job here — the Kotlin side writes the ID3 header itself (Mp3TagWriter)
// ahead of the frames this produces. LGPL; LAME is a static library of
// its own (bitchord_lame in CMakeLists), only this entry point is exported.

#include <jni.h>

#include <cstdint>
#include <cstdio>
#include <vector>

extern "C" {
#include "lame.h"
}

namespace {
constexpr int kFramesPerChunk = 4096;
}  // namespace

extern "C" JNIEXPORT jint JNICALL Java_com_music_bitchord_download_Mp3Exporter_nativeEncode(
    JNIEnv* env, jobject /*thiz*/, jstring pcmPath, jstring mp3Path,
    jint sampleRate, jint channels, jint bitRateKbps) {
  const char* pcm = env->GetStringUTFChars(pcmPath, nullptr);
  const char* out = env->GetStringUTFChars(mp3Path, nullptr);
  if (pcm == nullptr || out == nullptr) {
    if (pcm != nullptr) env->ReleaseStringUTFChars(pcmPath, pcm);
    if (out != nullptr) env->ReleaseStringUTFChars(mp3Path, out);
    return -1;
  }
  FILE* in = fopen(pcm, "rb");
  FILE* fout = fopen(out, "wb");
  int result = -2;
  lame_t lame = nullptr;
  if (in != nullptr && fout != nullptr) {
    lame = lame_init();
    if (lame != nullptr) {
      lame_set_in_samplerate(lame, sampleRate);
      lame_set_num_channels(lame, channels);
      lame_set_brate(lame, bitRateKbps);
      lame_set_mode(lame, channels == 1 ? MONO : JOINT_STEREO);
      lame_set_quality(lame, 2);
      if (lame_init_params(lame) >= 0) {
        result = 0;
        std::vector<short> samples(
            static_cast<size_t>(kFramesPerChunk) * static_cast<size_t>(channels));
        std::vector<unsigned char> buffer(
            8192 + (static_cast<size_t>(kFramesPerChunk) * static_cast<size_t>(channels) * 5) / 4 + 1024);
        while (true) {
          size_t read = fread(samples.data(), sizeof(short), samples.size(), in);
          int frames = channels > 0 ? static_cast<int>(read / static_cast<size_t>(channels)) : 0;
          if (frames == 0) break;
          int written = lame_encode_buffer_interleaved_short(
              lame, samples.data(), frames, buffer.data(),
              static_cast<int>(buffer.size()));
          if (written < 0) {
            result = -3;
            break;
          }
          if (written > 0 &&
              fwrite(buffer.data(), 1, static_cast<size_t>(written), fout) !=
                  static_cast<size_t>(written)) {
            result = -4;
            break;
          }
        }
        if (result == 0) {
          int written = lame_encode_flush(lame, buffer.data(),
                                          static_cast<int>(buffer.size()));
          if (written < 0) {
            result = -3;
          } else if (written > 0) {
            fwrite(buffer.data(), 1, static_cast<size_t>(written), fout);
          }
        }
      }
    }
  }
  if (lame != nullptr) lame_close(lame);
  if (in != nullptr) fclose(in);
  if (fout != nullptr) fclose(fout);
  env->ReleaseStringUTFChars(pcmPath, pcm);
  env->ReleaseStringUTFChars(mp3Path, out);
  return result;
}
