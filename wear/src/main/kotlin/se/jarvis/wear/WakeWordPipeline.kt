package se.jarvis.wear

/** One neural network step: takes a flat float input of [inputShape] and returns its flat output. */
fun interface TensorModel {
    fun run(input: FloatArray, inputShape: IntArray): FloatArray
}

/**
 * Streaming wake word detector, a Kotlin port of openWakeWord's feature pipeline. It uses the
 * "hey jarvis" model, which in tests fires just as strongly on "okay jarvis" (0.99 vs 0.99).
 *
 * Feed it 16 kHz mono 16-bit audio in chunks of [CHUNK_SAMPLES] (80 ms). For each chunk it
 * computes 8 mel frames, one 96-dim speech embedding from the last 76 mel frames, and a
 * wake word score from the last 16 embeddings.
 */
class WakeWordPipeline(
    private val melspectrogram: TensorModel,
    private val embedding: TensorModel,
    private val wakeWord: TensorModel,
) {
    private val raw = ShortArray(MEL_INPUT_SAMPLES)
    private val mel = ArrayDeque<FloatArray>()
    private val features = ArrayDeque<FloatArray>()
    private var chunksSeen = 0

    init {
        reset()
    }

    fun reset() {
        raw.fill(0)
        mel.clear()
        // openWakeWord starts its buffers with ones so the first predictions are stable.
        repeat(EMBEDDING_WINDOW) { mel.addLast(FloatArray(MEL_BINS) { 1f }) }
        features.clear()
        repeat(FEATURE_WINDOW) { features.addLast(FloatArray(EMBEDDING_DIM)) }
        chunksSeen = 0
    }

    /** Returns the wake word score (0 to 1) after adding [chunk], which must hold [CHUNK_SAMPLES] samples. */
    fun process(chunk: ShortArray): Float {
        require(chunk.size == CHUNK_SAMPLES) { "Expected $CHUNK_SAMPLES samples, got ${chunk.size}" }

        // Slide the raw buffer: keep the last 480 samples of context, then the new chunk.
        System.arraycopy(raw, CHUNK_SAMPLES, raw, 0, MEL_INPUT_SAMPLES - CHUNK_SAMPLES)
        System.arraycopy(chunk, 0, raw, MEL_INPUT_SAMPLES - CHUNK_SAMPLES, CHUNK_SAMPLES)

        val melOut = melspectrogram.run(FloatArray(MEL_INPUT_SAMPLES) { raw[it].toFloat() }, intArrayOf(1, MEL_INPUT_SAMPLES))
        for (frame in 0 until melOut.size / MEL_BINS) {
            mel.addLast(FloatArray(MEL_BINS) { melOut[frame * MEL_BINS + it] / 10f + 2f })
        }
        while (mel.size > EMBEDDING_WINDOW) mel.removeFirst()

        val embeddingInput = FloatArray(EMBEDDING_WINDOW * MEL_BINS)
        mel.forEachIndexed { i, frame -> frame.copyInto(embeddingInput, i * MEL_BINS) }
        features.addLast(embedding.run(embeddingInput, intArrayOf(1, EMBEDDING_WINDOW, MEL_BINS, 1)))
        while (features.size > FEATURE_WINDOW) features.removeFirst()

        val wakeInput = FloatArray(FEATURE_WINDOW * EMBEDDING_DIM)
        features.forEachIndexed { i, f -> f.copyInto(wakeInput, i * EMBEDDING_DIM) }
        val score = wakeWord.run(wakeInput, intArrayOf(1, FEATURE_WINDOW, EMBEDDING_DIM))[0]

        // Ignore predictions until the buffers hold only real audio (about 1.3 s).
        chunksSeen++
        return if (chunksSeen <= WARMUP_CHUNKS) 0f else score
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val CHUNK_SAMPLES = 1280
        const val MEL_INPUT_SAMPLES = CHUNK_SAMPLES + 480
        const val MEL_BINS = 32
        const val EMBEDDING_WINDOW = 76
        const val EMBEDDING_DIM = 96
        const val FEATURE_WINDOW = 16
        const val WARMUP_CHUNKS = FEATURE_WINDOW
    }
}
