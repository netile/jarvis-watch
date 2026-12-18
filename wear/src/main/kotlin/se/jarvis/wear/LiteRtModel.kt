package se.jarvis.wear

import android.content.Context
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/** Runs a .tflite model from the app's assets with LiteRT on the watch CPU. */
class LiteRtModel(context: Context, assetPath: String, private val outputSize: Int) : TensorModel, AutoCloseable {
    private val interpreter: Interpreter
    private var currentShape: IntArray? = null
    private val output: ByteBuffer = ByteBuffer.allocateDirect(outputSize * 4).order(ByteOrder.nativeOrder())

    init {
        val fd = context.assets.openFd(assetPath)
        val buffer = FileInputStream(fd.fileDescriptor).channel.use {
            it.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
        }
        interpreter = Interpreter(buffer, Interpreter.Options().setNumThreads(1))
    }

    override fun run(input: FloatArray, inputShape: IntArray): FloatArray {
        if (!inputShape.contentEquals(currentShape)) {
            interpreter.resizeInput(0, inputShape)
            interpreter.allocateTensors()
            currentShape = inputShape
        }
        val inputBuffer = ByteBuffer.allocateDirect(input.size * 4).order(ByteOrder.nativeOrder())
        inputBuffer.asFloatBuffer().put(input)
        output.rewind()
        interpreter.run(inputBuffer, output)
        output.rewind()
        return FloatArray(outputSize).also { output.asFloatBuffer().get(it) }
    }

    override fun close() = interpreter.close()
}
