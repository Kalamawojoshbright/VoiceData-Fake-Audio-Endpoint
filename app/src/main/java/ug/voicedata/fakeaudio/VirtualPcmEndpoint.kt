package ug.voicedata.fakeaudio

import java.util.concurrent.ArrayBlockingQueue

/** App-local software endpoint; not registered as an Android system audio device. */
class VirtualPcmEndpoint(capacity: Int = 32) {
    private val queue = ArrayBlockingQueue<ByteArray>(capacity)
    fun write(frame: ByteArray): Boolean = queue.offer(frame.copyOf())
    fun read(): ByteArray? = queue.poll()
    fun clear() = queue.clear()
}
