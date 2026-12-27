package com.nhom9.quanlychitieu.ui.transaction

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.InputFilter
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelProvider
import com.nhom9.quanlychitieu.R
import com.nhom9.quanlychitieu.model.InputAmountParser
import java.io.File
import java.io.IOException

internal class QuickInputController(private val activity: AppCompatActivity) {
    private lateinit var receipt: ReceiptScanViewModel
    private lateinit var amount: EditText
    private lateinit var note: EditText
    private lateinit var canEdit: () -> Boolean
    private var pendingPhoto: File? = null
    private var sourceDialog: AlertDialog? = null

    private val speech = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (!::amount.isInitialized) return@registerForActivityResult
        when (result.resultCode) {
            Activity.RESULT_OK -> {
                val transcript = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                    ?.firstOrNull { it.isNotBlank() }?.trim()
                if (transcript == null) message(R.string.quick_input_voice_empty)
                else showReview(transcript, isReceipt = false)
            }
            Activity.RESULT_CANCELED -> message(R.string.quick_input_voice_cancelled)
            RecognizerIntent.RESULT_NO_MATCH -> message(R.string.quick_input_voice_empty)
            else -> message(R.string.quick_input_voice_failed)
        }
    }
    private val picker = activity.registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (::receipt.isInitialized && uri != null) receipt.recognize(uri)
    }
    private val camera = activity.registerForActivityResult(object : ActivityResultContracts.TakePicture() {
        override fun createIntent(context: Context, input: Uri): Intent =
            super.createIntent(context, input).apply {
                clipData = ClipData.newRawUri(null, input)
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
    }) { success ->
        val photo = pendingPhoto
        pendingPhoto = null
        if (!success || !::receipt.isInitialized) {
            photo?.delete()
        } else if (photo == null) {
            message(R.string.quick_input_image_unreadable)
        } else {
            runCatching { photoUri(photo) }.onSuccess { receipt.recognize(it, photo) }.onFailure {
                photo.delete()
                message(R.string.quick_input_image_unreadable)
            }
        }
    }

    fun bind(savedState: Bundle?, amount: EditText, note: EditText, canEdit: () -> Boolean) {
        this.amount = amount
        this.note = note
        this.canEdit = canEdit
        pendingPhoto = savedState?.getString(PHOTO_NAME)?.let {
            File(File(activity.cacheDir, RECEIPT_PATH), it)
        }
        receipt = ViewModelProvider(activity)[ReceiptScanViewModel::class.java]
        activity.findViewById<View>(R.id.btnMic).setOnClickListener { startSpeech() }
        activity.findViewById<View>(R.id.btnScanReceipt).setOnClickListener { chooseReceiptSource() }
        activity.supportFragmentManager.setFragmentResultListener(QuickInputReviewDialog.RESULT, activity) { _, data ->
            if (canEdit()) {
                data.getString(QuickInputReviewDialog.AMOUNT)?.let(amount::setText)
                data.getString(QuickInputReviewDialog.NOTE)?.let(note::setText)
            }
        }
        receipt.state.observe(activity) { state ->
            updateControls()
            when (state) {
                ReceiptScanViewModel.State.Idle, ReceiptScanViewModel.State.Reading -> return@observe
                is ReceiptScanViewModel.State.Recognized -> showReview(state.text, isReceipt = true)
                ReceiptScanViewModel.State.Empty -> message(R.string.quick_input_receipt_empty)
                ReceiptScanViewModel.State.Unreadable -> message(R.string.quick_input_image_unreadable)
                ReceiptScanViewModel.State.Failed -> message(R.string.quick_input_receipt_failed)
            }
            receipt.consumeResult()
        }
        updateControls()
    }

    fun updateControls() {
        if (!::receipt.isInitialized) return
        val reading = receipt.state.value == ReceiptScanViewModel.State.Reading
        val enabled = canEdit() && !reading
        activity.findViewById<View>(R.id.btnMic).isEnabled = enabled
        activity.findViewById<View>(R.id.btnScanReceipt).isEnabled = enabled
        activity.findViewById<View>(R.id.receiptProgress).visibility = if (reading) View.VISIBLE else View.GONE
        activity.findViewById<TextView>(R.id.txtReceiptInputStatus).setText(
            if (reading) R.string.quick_input_receipt_reading else R.string.quick_input_receipt_hint
        )
    }

    fun saveState(state: Bundle) {
        state.putString(PHOTO_NAME, pendingPhoto?.name)
    }

    fun destroy() {
        sourceDialog?.dismiss()
        if (activity.isFinishing) pendingPhoto?.delete()
    }

    private fun startSpeech() {
        if (!canEdit()) return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, activity.getString(R.string.quick_input_voice_prompt))
        try {
            speech.launch(intent)
        } catch (_: ActivityNotFoundException) {
            message(R.string.quick_input_voice_unavailable)
        } catch (_: SecurityException) {
            message(R.string.quick_input_voice_failed)
        }
    }

    private fun chooseReceiptSource() {
        if (!canEdit()) return
        sourceDialog = AlertDialog.Builder(activity)
            .setTitle(R.string.quick_input_receipt_title)
            .setItems(arrayOf(
                activity.getString(R.string.quick_input_pick_photo),
                activity.getString(R.string.quick_input_take_photo)
            )) { _, choice ->
                if (choice == 0) pickImage() else takePhoto()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun pickImage() {
        try {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (_: ActivityNotFoundException) {
            message(R.string.quick_input_picker_unavailable)
        } catch (_: SecurityException) {
            message(R.string.quick_input_picker_unavailable)
        }
    }

    private fun takePhoto() {
        val photo = try {
            val directory = File(activity.cacheDir, RECEIPT_PATH)
            directory.mkdirs()
            File.createTempFile("receipt-", ".jpg", directory)
        } catch (_: IOException) {
            message(R.string.quick_input_camera_failed)
            return
        }
        pendingPhoto = photo
        runCatching { camera.launch(photoUri(photo)) }.onFailure { error ->
            pendingPhoto = null
            photo.delete()
            message(if (error is ActivityNotFoundException) R.string.quick_input_camera_unavailable
            else R.string.quick_input_camera_failed)
        }
    }

    private fun photoUri(photo: File): Uri =
        FileProvider.getUriForFile(activity, "${activity.packageName}.files", photo)

    private fun showReview(text: String, isReceipt: Boolean) {
        val manager = activity.supportFragmentManager
        if (activity.isFinishing || manager.isStateSaved || !canEdit()) return
        val suggested = if (isReceipt) InputAmountParser.fromReceipt(text) else InputAmountParser.fromSpeech(text)
        val noteLimit = note.filters.filterIsInstance<InputFilter.LengthFilter>()
            .firstOrNull()?.max ?: 500
        val recognizedNote = if (isReceipt) text.lineSequence().first().trim() else text
        val suggestedNote = listOf(note.text.toString(), recognizedNote)
            .filter(String::isNotBlank).joinToString("\n").take(noteLimit)
        QuickInputReviewDialog.create(
            isReceipt, text, amount.text.toString(), suggestedNote, suggested, noteLimit
        ).show(manager, QuickInputReviewDialog.TAG)
    }

    private fun message(@StringRes text: Int) {
        if (!activity.isFinishing) Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val RECEIPT_PATH = "receipts"
        const val PHOTO_NAME = "pending_receipt_photo"
    }
}
