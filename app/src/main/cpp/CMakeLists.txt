cmake_minimum_required(VERSION 3.22.1)
project(opentts_native LANGUAGES C)

# RNNoise (Xiph.Org / Mozilla, BSD-3) — recurrent-neural-network speech denoiser with the model
# weights embedded in rnn_data.c. Exposed to Kotlin through rnnoise_jni.c.
add_library(rnnoise_jni SHARED
        rnnoise_jni.c
        rnnoise/celt_lpc.c
        rnnoise/denoise.c
        rnnoise/kiss_fft.c
        rnnoise/pitch.c
        rnnoise/rnn.c
        rnnoise/rnn_data.c)

target_include_directories(rnnoise_jni PRIVATE rnnoise)
target_compile_options(rnnoise_jni PRIVATE -O2 -fvisibility=hidden -Wall)
target_compile_definitions(rnnoise_jni PRIVATE)
set_target_properties(rnnoise_jni PROPERTIES C_VISIBILITY_PRESET hidden)
