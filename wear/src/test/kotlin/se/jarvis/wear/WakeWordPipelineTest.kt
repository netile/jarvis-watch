package se.jarvis.wear

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class WakeWordPipelineTest {
    private val shapes = mutableListOf<IntArray>()

    private val pipeline = WakeWordPipeline(
        melspectrogram = { _, shape -> shapes += shape; FloatArray(8 * 32) { 10f } },
        embedding = { input, shape -> shapes += shape; FloatArray(96) { input.last() } },
        wakeWord = { input, shape -> shapes += shape; floatArrayOf(input.last() / 10f) },
    )

    @Test
    fun feedsModelsTheShapesOpenWakeWordUses() {
        pipeline.process(ShortArray(WakeWordPipeline.CHUNK_SAMPLES))
        assertArrayEquals(intArrayOf(1, 1760), shapes[0])
        assertArrayEquals(intArrayOf(1, 76, 32, 1), shapes[1])
        assertArrayEquals(intArrayOf(1, 16, 96), shapes[2])
    }

    @Test
    fun staysSilentDuringWarmUpThenScores() {
        repeat(WakeWordPipeline.WARMUP_CHUNKS) {
            assertEquals(0f, pipeline.process(ShortArray(WakeWordPipeline.CHUNK_SAMPLES)), 0f)
        }
        // Mel 10 -> 10/10 + 2 = 3, passed through the fake embedding, then /10.
        assertEquals(0.3f, pipeline.process(ShortArray(WakeWordPipeline.CHUNK_SAMPLES)), 1e-6f)
    }
}
