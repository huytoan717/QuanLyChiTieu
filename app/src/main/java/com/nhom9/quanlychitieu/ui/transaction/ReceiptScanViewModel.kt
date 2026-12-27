package com.nhom9.quanlychitieu.ui.transaction

import android.app.Application
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

internal class ReceiptScanViewModel(application: Application) : AndroidViewModel(application) {
    sealed interface State {
        data object Idle : State
        data object Reading : State
        data class Recognized(val text: String) : State
        data object Empty : State
        data object Unreadable : State
        data object Failed : State
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val mutableState = MutableLiveData<State>(State.Idle)
    val state: LiveData<State> = mutableState

    fun recognize(uri: Uri, temporaryPhoto: File? = null) {
        if (mutableState.value == State.Reading) {
            temporaryPhoto?.delete()
            return
        }
        mutableState.value = State.Reading
        worker.execute {
            val result = try {
                val image = readImage(uri)
                val text = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).use {
                    Tasks.await(it.process(image)).text.trim()
                }
                if (text.isEmpty()) State.Empty else State.Recognized(text)
            } catch (_: IOException) {
                State.Unreadable
            } catch (_: IllegalArgumentException) {
                State.Unreadable
            } catch (_: SecurityException) {
                State.Unreadable
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                State.Failed
            } catch (_: Exception) {
                State.Failed
            } finally {
                temporaryPhoto?.delete()
            }
            mutableState.postValue(result)
        }
    }

    fun consumeResult() {
        mutableState.value = State.Idle
    }

    private fun readImage(uri: Uri): InputImage {
        val application = getApplication<Application>()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return InputImage.fromFilePath(application, uri)
        }
        val source = ImageDecoder.createSource(application.contentResolver, uri)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val size = info.size
            val longest = maxOf(size.width, size.height)
            if (longest > MAX_IMAGE_EDGE) {
                val scale = MAX_IMAGE_EDGE.toDouble() / longest
                decoder.setTargetSize(
                    (size.width * scale).toInt().coerceAtLeast(1),
                    (size.height * scale).toInt().coerceAtLeast(1)
                )
            }
        }
        return InputImage.fromBitmap(bitmap, 0)
    }

    override fun onCleared() {
        // Let any in-flight task finish releasing the recognizer and the temporary photo.
        worker.shutdown()
    }

    private companion object {
        const val MAX_IMAGE_EDGE = 2_560
    }
}
