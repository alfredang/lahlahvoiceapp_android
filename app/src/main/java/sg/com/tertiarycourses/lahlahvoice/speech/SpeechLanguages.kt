package sg.com.tertiarycourses.lahlahvoice.speech

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import sg.com.tertiarycourses.lahlahvoice.core.Languages

/**
 * What the phone's own recogniser can hear, and under which names: Google's calls Mandarin
 * "cmn-Hans-CN", and asking it for "zh-CN" finds nothing. Known from Android 13.
 */
object SpeechLanguages {
    data class Support(val installed: List<String>, val pending: List<String>, val available: List<String>) {
        /** The recogniser's name for a language, or null when it can't hear it. */
        fun nameOf(tag: String) = Languages.match(tag, installed + pending + available)
        fun isInstalled(tag: String) = Languages.match(tag, installed) != null
        fun isPending(tag: String) = Languages.match(tag, pending) != null
    }

    private val state = MutableStateFlow<Support?>(null)
    /** Null until the recogniser has answered, or when the phone can't say. */
    val support: StateFlow<Support?> = state.asStateFlow()

    /**
     * Asks again, since packs arrive in the background. [done] runs once, within half a second.
     * Not during a dictation: closing this recogniser disconnects the one that's listening.
     */
    fun refresh(context: Context, done: () -> Unit = {}) {
        val handler = Handler(Looper.getMainLooper())
        var answered = false
        fun answer() {
            if (!answered) { answered = true; done() }
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        ) return answer()
        runCatching {
            val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            recognizer.checkRecognitionSupport(intent("en-US"), context.mainExecutor, object : RecognitionSupportCallback {
                override fun onSupportResult(result: RecognitionSupport) {
                    state.value = Support(
                        result.installedOnDeviceLanguages, result.pendingOnDeviceLanguages, result.supportedOnDeviceLanguages,
                    )
                    recognizer.destroy()
                    answer()
                }

                override fun onError(error: Int) {
                    recognizer.destroy()
                    answer()
                }
            })
        }.onFailure { answer() }
        handler.postDelayed({ answer() }, 500)
    }

    /** Fetches a language for the phone's own recogniser, so it can be heard offline. */
    fun download(context: Context, tag: String) = refresh(context) {
        val known = state.value ?: return@refresh
        val name = known.nameOf(tag) ?: return@refresh
        if (known.isInstalled(tag) || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@refresh
        runCatching {
            val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            recognizer.triggerModelDownload(intent(name))
            // Give the request time to leave before letting go of the recogniser.
            Handler(Looper.getMainLooper()).postDelayed({ recognizer.destroy() }, 5_000)
        }
    }

    /**
     * Fetches the languages the app chose by itself, such as Mandarin in Singapore. Android asks the
     * user before each download, so this runs once per language, in the app and never in the keyboard.
     */
    fun downloadOnce(context: Context, tags: List<String>) {
        val prefs = context.getSharedPreferences("speech", Context.MODE_PRIVATE)
        val new = tags.firstOrNull { !prefs.getBoolean(it, false) } ?: return
        prefs.edit().putBoolean(new, true).apply()
        download(context, new)
    }

    private fun intent(tag: String) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
}
