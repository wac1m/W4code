package dev.myagent.app.voice

/** Offline, English-only dictation using Vosk (small English model bundled in assets/model-en). */
interface Dictation {
    fun start(onPartial: (String) -> Unit, onFinal: (String) -> Unit)
    fun stop()
}
// TODO: VoskDictation: unpack assets/model-en on first run, stream AudioRecord (16 kHz mono) into Recognizer.
