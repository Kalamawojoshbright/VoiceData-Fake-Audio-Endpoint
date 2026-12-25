package ug.voicedata.fakeaudio

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.media.*
import android.os.Bundle
import android.view.ViewGroup
import android.graphics.Typeface
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.sin

class MainActivity : Activity() {
    private val endpoint = VirtualPcmEndpoint()
    private lateinit var status: TextView
    private lateinit var messageInput: EditText
    private val sampleRate = AcousticModem.SAMPLE_RATE
    private var pendingMicAction: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28, 28, 28, 20) }
        val title = TextView(this).apply { text = "VoiceData · Acoustic Link"; textSize = 22f; setTypeface(null, Typeface.BOLD) }
        status = TextView(this).apply { textSize = 14f; text = "Ready. Put two phones near each other. Receiver: tap Listen first."; setPadding(0, 16, 0, 16) }
        messageInput = EditText(this).apply { setSingleLine(true); hint = "Text to transmit"; setText("HELLO FROM VOICEDATA") }
        layout.addView(title); layout.addView(status); layout.addView(messageInput)
        layout.addView(makeButton("1. Send message through speaker") { sendAcousticMessage() })
        layout.addView(makeButton("2. Listen and decode through microphone") { requestMicAndListen() })
        layout.addView(makeButton("3. Test app-local byte loopback") { runLoopbackTest() })
        layout.addView(makeButton("4. Play 1 kHz audio test tone") { playTone() })
        layout.addView(TextView(this).apply {
            text = "Acoustic mode uses audible FSK tones (1200/2200 Hz) to carry bytes. It needs a speaker-to-microphone audio path. This is not direct modem injection and is not yet verified over a cellular call."
            textSize = 12f; setPadding(0, 16, 0, 0)
        })
        setContentView(layout)
    }

    private fun makeButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label; setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }
    }
    private fun setStatus(message: String) { runOnUiThread { status.text = message } }

    private fun sendAcousticMessage() {
        val message = messageInput.text.toString()
        if (message.isBlank()) { setStatus("Enter a message first."); return }
        thread {
            var track: AudioTrack? = null
            try {
                val payload = message.toByteArray(Charsets.UTF_8)
                val pcm = AcousticModem.encode(payload)
                val minBuffer = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
                track = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setBufferSizeInBytes(maxOf(minBuffer, pcm.size * 2)).setTransferMode(AudioTrack.MODE_STATIC).build()
                val written = track.write(pcm, 0, pcm.size)
                if (written < 0) throw IllegalStateException("AudioTrack write error $written")
                track.play()
                setStatus("Transmitting ${payload.size} bytes through speaker. Keep receiver listening.")
                Thread.sleep(pcm.size * 1000L / sampleRate + 300)
                setStatus("Transmission finished. Sender sent $written PCM samples. Check receiver.")
            } catch (e: Exception) { setStatus("Speaker transmission failed: ${e.message}") }
            finally { try { track?.stop() } catch (_: Exception) {}; track?.release() }
        }
    }

    private fun requestMicAndListen() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingMicAction = { listenAndDecode() }
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 71)
        } else listenAndDecode()
    }

    private fun listenAndDecode() { thread {
        var recorder: AudioRecord? = null
        try {
            val minBuffer = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuffer <= 0) throw IllegalStateException("Unsupported microphone audio format ($minBuffer)")
            recorder = AudioRecord(MediaRecorder.AudioSource.MIC, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer, sampleRate * 2))
            if (recorder.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("AudioRecord did not initialize")
            val samples = ShortArray(sampleRate * 12)
            setStatus("Listening for up to 12 seconds. Start the sender now.")
            recorder.startRecording()
            var offset = 0
            while (offset < samples.size) {
                val n = recorder.read(samples, offset, samples.size - offset)
                if (n <= 0) break
                offset += n
            }
            recorder.stop()
            val decoded = AcousticModem.decode(samples.copyOf(offset))
            if (decoded != null) {
                val text = decoded.toString(Charsets.UTF_8)
                setStatus("DECODE SUCCESS · CRC valid\nRecovered ${decoded.size} bytes:\n$text")
            } else setStatus("No valid packet decoded. Try phones closer together, quieter surroundings, and tap Listen before Send.")
        } catch (e: Exception) { setStatus("Microphone receive failed: ${e.message}") }
        finally { recorder?.release() }
    } }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 71 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            val action = pendingMicAction; pendingMicAction = null; action?.invoke()
        } else if (requestCode == 71) setStatus("Microphone permission denied; no recording performed.")
    }

    private fun runLoopbackTest() {
        endpoint.clear()
        val sent = "VDFA|HELLO|0123456789".toByteArray(Charsets.UTF_8)
        val accepted = endpoint.write(sent)
        val received = endpoint.read()
        val pass = accepted && received != null && sent.contentEquals(received)
        setStatus("App-local software endpoint: ${if (pass) "PASS" else "FAIL"}\nThis test does not use speaker/microphone.")
    }

    private fun playTone() { thread {
        var track: AudioTrack? = null
        try {
            val durationMs = 1000
            val pcm = ShortArray(sampleRate * durationMs / 1000) { i -> (sin(2.0 * PI * 1000.0 * i / sampleRate) * 7000).toInt().toShort() }
            val minBuffer = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(maxOf(minBuffer, pcm.size * 2)).setTransferMode(AudioTrack.MODE_STATIC).build()
            val written = track.write(pcm, 0, pcm.size)
            if (written < 0) throw IllegalStateException("AudioTrack write error $written")
            track.play(); Thread.sleep(durationMs.toLong() + 150)
            setStatus("AudioTrack tone test completed ($written samples).")
        } catch (e: Exception) { setStatus("Audio output failed: ${e.message}") }
        finally { try { track?.stop() } catch (_: Exception) {}; track?.release() }
    } }
}
