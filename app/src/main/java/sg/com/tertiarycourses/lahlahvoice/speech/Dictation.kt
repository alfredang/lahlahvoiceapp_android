package sg.com.tertiarycourses.lahlahvoice.speech

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.RequiresApi
import sg.com.tertiarycourses.lahlahvoice.BuildConfig
import sg.com.tertiarycourses.lahlahvoice.core.HeardText
import java.io.File
import kotlin.concurrent.thread

/**
 * One dictation with Android's speech recogniser. It uses the on-device recogniser when the phone
 * has one (Android 12+ with the language downloaded), so audio stays on the phone. Must be used
 * from the main thread.
 *
 * With several languages it listens for all of them and writes in the one being spoken. Android has
 * done that by itself since version 14; older phones, and recognisers that can't, use the first.
 *
 * Long pauses don't end it: it keeps listening and joins the pieces until [stop] is called.
 */
class Dictation(
    private val context: Context,
    private val languageTags: List<String>,
    private val onPartial: (String) -> Unit,
    private val onLevel: (Float) -> Unit,
    /** The text, and the language it was heard in when the recogniser says. */
    private val onFinished: (String, String?) -> Unit,
    private val onError: (String) -> Unit,
) {
    private var recognizer: SpeechRecognizer? = null
    private val pieces = mutableListOf<String>()
    private var stopping = false
    private var finished = false
    /** The words heard so far in the current piece, in case the final result never comes. */
    private var heard = HeardText()
    private var switchedTo: String? = null
    private val handler = Handler(Looper.getMainLooper())

    /** Cleared when the on-device recogniser lacks this language, to use the standard one. */
    private var preferOnDevice = true

    /** Cleared when the recogniser can't listen for several languages at once. */
    private var detectLanguages = languageTags.size > 1 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
    private var detected: String? = null

    /** Failures in a row to start listening again. They pass, so they don't end the dictation. */
    private var retries = 0

    val isOnDevice: Boolean
        get() = preferOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    fun start() {
        if (!SpeechRecognizer.isRecognitionAvailable(context) && !isOnDevice) {
            onError("This phone has no speech recogniser. Install or update the Google app.")
            return
        }
        listen()
    }

    /** Finish: the recogniser delivers what it heard, then [onFinished] runs once. */
    fun stop() {
        stopping = true
        val active = recognizer ?: return finish()
        active.stopListening()
        // Some recognisers never call back when they heard nothing. Don't wait forever.
        handler.postDelayed({
            if (!finished) {
                keepHeard()
                finish()
            }
        }, 2500)
    }

    fun cancel() {
        finished = true
        handler.removeCallbacksAndMessages(null)
        recognizer?.cancel()
        release()
    }

    private fun listen() {
        heard = HeardText()
        switchedTo = null
        // The same recogniser listens again after a pause: letting go of it would cut off the service.
        recognizer?.let { return it.startListening(recognitionIntent()) }
        val recognizer = if (isOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            SpeechRecognizer.createSpeechRecognizer(context)
        }
        this.recognizer = recognizer
        recognizer.setRecognitionListener(listener)
        recognizer.startListening(recognitionIntent())
    }

    /** The chosen languages, in the recogniser's own names, without those it can't hear. */
    private fun names(): List<String> {
        val support = SpeechLanguages.support.value.takeIf { isOnDevice } ?: return languageTags
        val main = languageTags.first()
        return listOf(support.nameOf(main) ?: main) + languageTags.drop(1).mapNotNull(support::nameOf)
    }

    /** Starting again right after a pause can fail for a moment, so wait and try again. */
    private fun listenAgain() {
        retries += 1
        release()
        handler.postDelayed({ if (!finished) { if (stopping) finish() else listen() } }, 150L * retries)
    }

    private fun recognitionIntent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            val tags = ArrayList(names())
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, tags.first())
            if (detectLanguages && tags.size > 1 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
                putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES, tags)
                putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH, RecognizerIntent.LANGUAGE_SWITCH_HIGH_PRECISION)
                putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES, tags)
            }
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            if (BuildConfig.DEBUG && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) testClip()
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            // Let the speaker pause to think without ending the dictation.
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 4000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 4000L)
        }

    /**
     * Debug builds only: hears files/test.pcm (16 kHz, mono, 16-bit) once instead of the microphone,
     * to check recognition where there's no one to speak.
     */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun Intent.testClip() {
        val clip = File(context.filesDir, "test.pcm").takeIf { it.exists() } ?: return
        val sound = clip.readBytes()
        val (reader, writer) = ParcelFileDescriptor.createPipe()
        // At the speed of speech: a tenth of a second at a time.
        thread {
            runCatching {
                ParcelFileDescriptor.AutoCloseOutputStream(writer).use { out ->
                    for (start in sound.indices step 3200) {
                        out.write(sound, start, minOf(3200, sound.size - start))
                        Thread.sleep(100)
                    }
                }
            }
        }
        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, reader)
        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16_000)
        clip.delete()
    }

    /** The on-device recogniser has no pack for this language yet: fetch it, and carry on now. */
    private fun fallBackFromOnDevice() {
        val onDevice = recognizer
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { onDevice?.triggerModelDownload(recognitionIntent()) }
        }
        preferOnDevice = false
        release()
        listen()
    }

    private fun keepHeard() {
        if (heard.text.isNotBlank()) pieces += heard.text
        heard = HeardText()
    }

    private fun currentText(extra: String = "") =
        (pieces + extra).filter { it.isNotBlank() }.joinToString(" ")

    private fun finish() {
        if (finished) return
        finished = true
        handler.removeCallbacksAndMessages(null)
        release()
        onFinished(currentText(), detected)
    }

    private fun release() {
        recognizer?.destroy()
        recognizer = null
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) = onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onLanguageDetection(results: Bundle) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val language = results.getString(SpeechRecognizer.DETECTED_LANGUAGE)
                val switched = results.getInt(SpeechRecognizer.LANGUAGE_SWITCH_RESULT) ==
                    SpeechRecognizer.LANGUAGE_SWITCH_RESULT_SUCCEEDED
                if (switched && language != switchedTo) {
                    switchedTo = language
                    heard.languageChanged()
                }
                val confidence = results.getInt(SpeechRecognizer.LANGUAGE_DETECTION_CONFIDENCE_LEVEL)
                if (confidence >= SpeechRecognizer.LANGUAGE_DETECTION_CONFIDENCE_LEVEL_CONFIDENT) {
                    results.getString(SpeechRecognizer.DETECTED_LANGUAGE)?.let { detected = it }
                }
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            heard.update(text)
            retries = 0
            onPartial(currentText(heard.text))
        }

        override fun onResults(results: Bundle?) {
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            heard.update(text)
            keepHeard()
            // The recogniser ended on a pause. Keep listening unless the user finished.
            if (stopping) finish() else listen()
        }

        override fun onError(error: Int) {
            // Words already heard outlast the error, for example when it ends on a long pause.
            keepHeard()
            when {
                // Silence or nothing recognised: keep going, or finish with what we have.
                error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                    if (stopping || finished) finish() else listen()
                error == SpeechRecognizer.ERROR_CLIENT && stopping -> finish()
                error in passingErrors && !stopping && retries < 4 -> listenAgain()
                // Several languages at once is the likelier problem, so try the main one alone first.
                detectLanguages && error in languageErrors && !stopping -> {
                    detectLanguages = false
                    listen()
                }
                isOnDevice && error in languageErrors && !stopping -> fallBackFromOnDevice()
                pieces.isNotEmpty() -> finish()
                else -> {
                    finished = true
                    release()
                    onError(message(error))
                }
            }
        }
    }

    private val passingErrors = setOf(
        SpeechRecognizer.ERROR_SERVER_DISCONNECTED, SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
        SpeechRecognizer.ERROR_TOO_MANY_REQUESTS, SpeechRecognizer.ERROR_CLIENT,
    )

    private val languageErrors = setOf(
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
        SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
    )

    private fun message(error: Int) = when (error) {
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "LahLah Voice needs microphone access. Open the app to allow it."
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            "Speech recognition needs the offline language pack. Download it in your phone's speech settings."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "The microphone is busy. Try again in a moment."
        SpeechRecognizer.ERROR_AUDIO -> "The microphone couldn't be opened."
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
            "This language isn't available for speech recognition on this phone."
        else -> "Didn't catch that. Try again."
    }
}
