# Makes language detection respect audio_ctx. Upstream applies it only after detection, so detection always
# reads a full 30 seconds even when the speech is much shorter.
file(READ src/whisper.cpp source)
set(before "    result_all.clear();\n\n    if (n_samples > 0) {\n        // compute log mel spectrogram")
set(after "    result_all.clear();\n    state->exp_n_audio_ctx = params.audio_ctx;\n\n    if (n_samples > 0) {\n        // compute log mel spectrogram")
string(FIND "${source}" "${after}" done)
if(done EQUAL -1)
    string(FIND "${source}" "${before}" at)
    if(at EQUAL -1)
        message(FATAL_ERROR "whisper.cpp changed; update patch-whisper.cmake")
    endif()
    string(REPLACE "${before}" "${after}" source "${source}")
    file(WRITE src/whisper.cpp "${source}")
endif()
