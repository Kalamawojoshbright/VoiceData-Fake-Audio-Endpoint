package ug.voicedata.fakeaudio

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.media.*
import android.os.Bundle
import android.view.ViewGroup
import android.graphics.Typeface
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.sin

class MainActivity : Activity() {
    private val endpoint = VirtualPcmEndpoint()
    private lateinit var status: TextView
    private val sampleRate = 16000

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 36, 32, 24) }
        val title = TextView(this).apply { text = "VoiceData · Fake Audio Endpoint v0.1"; textSize = 22f; setTypeface(null, Typeface.BOLD) }
        status = TextView(this).apply { textSize = 15f; text = "Ready. App-local software endpoint."; setPadding(0, 24, 0, 24) }
        layout.addView(title); layout.addView(status)
        layout.addView(makeButton("1. Test virtual endpoint loopback") { runLoopbackTest() })
        layout.addView(makeButton("2. Play test tone through Android audio output") { playTone() })
        layout.addView(makeButton("3. Record 2 seconds from microphone") { requestMicAndRecord() })
        layout.addView(TextView(this).apply {
            text = "Important: this app is not a system microphone/speaker. Loopback is app-local. AudioTrack and AudioRecord use normal Android APIs; neither injects data into a SIM modem or cellular call uplink."
            textSize = 13f; setPadding(0, 22, 0, 0)
        })
        setContentView(layout)
    }

    private fun makeButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label; setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 12 }
    }
    private fun setStatus(message: String) { runOnUiThread { status.text = message } }

    private fun runLoopbackTest() {
        endpoint.clear()
        val sent = "VDFA|HELLO|0123456789".toByteArray(Charsets.UTF_8)
        val accepted = endpoint.write(sent)
        val received = endpoint.read()
        val pass = accepted && received != null && sent.contentEquals(received)
        setStatus("App-local endpoint: ${if (pass) "PASS" else "FAIL"}\nSent ${sent.size} bytes; received ${received?.size ?: 0}; identical=${received?.contentEquals(sent) == true}.\nThis proves only the in-app software route.")
    }

    private fun playTone() { thread {
        var track: AudioTrack? = null
        try {
            val durationMs = 1200
            val pcm = ShortArray(sampleRate * durationMs / 1000) { i -> (sin(2.0 * PI * 1000.0 * i / sampleRate) * 7000).toInt().toShort() }
            val minBuffer = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(maxOf(minBuffer, pcm.size * 2)).setTransferMode(AudioTrack.MODE_STATIC).build()
            val written = track.write(pcm, 0, pcm.size)
            if (written < 0) throw IllegalStateException("AudioTrack write error $written")
            track.play(); Thread.sleep(durationMs.toLong() + 150)
            setStatus("AudioTrack output completed ($written samples written). Ordinary speaker/headphone output only.")
        } catch (e: Exception) { setStatus("Audio output failed: ${e.message}") }
        finally { try { track?.stop() } catch (_: Exception) {}; track?.release() }
    } }

    private fun requestMicAndRecord() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 71); return
        }
        recordMic()
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 71 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) recordMic()
        else if (requestCode == 71) setStatus("Microphone permission denied; no recording performed.")
    }
    private fun recordMic() { thread {
        var recorder: AudioRecord? = null
        try {
            val minBuffer = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuffer <= 0) throw IllegalStateException("Unsupported microphone audio format ($minBuffer)")
            recorder = AudioRecord(MediaRecorder.AudioSource.MIC, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer, sampleRate))
            if (recorder.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("AudioRecord did not initialize")
            val samples = ShortArray(sampleRate * 2); recorder.startRecording()
            var offset = 0
            while (offset < samples.size) { val n = recorder.read(samples, offset, samples.size - offset); if (n <= 0) break; offset += n }
            recorder.stop()
            setStatus("AudioRecord captured $offset samples from the default microphone. It does not capture cellular call audio.")
        } catch (e: Exception) { setStatus("Microphone test failed: ${e.message}") }
        finally { recorder?.release() }
    } }
}
