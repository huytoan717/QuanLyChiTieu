package com.nhom9.quanlychitieu.ui.transaction

import android.app.Dialog
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.text.method.TextKeyListener
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import com.nhom9.quanlychitieu.R
import com.nhom9.quanlychitieu.model.VndAmount

class QuickInputReviewDialog : DialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val input = requireArguments()
        val builder = AlertDialog.Builder(requireContext())
        val content = requireActivity().layoutInflater.cloneInContext(builder.context)
            .inflate(R.layout.dialog_quick_input_review, FrameLayout(builder.context), false)
        val amount = content.findViewById<EditText>(R.id.edtQuickInputAmount)
        val note = content.findViewById<EditText>(R.id.edtQuickInputNote)
        amount.keyListener = TextKeyListener.getInstance()
        amount.setRawInputType(InputType.TYPE_CLASS_NUMBER)
        amount.setText(input.getString(AMOUNT))
        note.filters = arrayOf(InputFilter.LengthFilter(input.getInt(NOTE_LIMIT)))
        note.setText(input.getString(NOTE))
        content.findViewById<TextView>(R.id.txtQuickInputRecognized).text = input.getString(TEXT)
        if (!input.getBoolean(HAS_AMOUNT)) {
            content.findViewById<TextView>(R.id.txtQuickInputReviewHint)
                .setText(R.string.quick_input_amount_not_found)
        }
        val title = if (input.getBoolean(RECEIPT)) R.string.quick_input_receipt_review
        else R.string.quick_input_voice_review
        val dialog = builder
            .setTitle(title)
            .setView(content)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.quick_input_apply, null)
            .create()
        dialog.setOnShowListener {
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val rawAmount = amount.text.toString().trim()
                val parsedAmount = VndAmount.parse(rawAmount)
                if (rawAmount.isNotEmpty() && parsedAmount == null) {
                    amount.error = getString(R.string.transaction_amount_required)
                    amount.requestFocus()
                } else {
                    parentFragmentManager.setFragmentResult(RESULT, Bundle().apply {
                        putString(AMOUNT, parsedAmount?.let(VndAmount::format))
                        putString(NOTE, note.text.toString())
                    })
                    dismiss()
                }
            }
        }
        return dialog
    }

    companion object {
        const val TAG = "quick_input_review"
        const val RESULT = "quick_input_result"
        const val AMOUNT = "amount"
        const val NOTE = "note"
        private const val TEXT = "text"
        private const val RECEIPT = "receipt"
        private const val HAS_AMOUNT = "has_amount"
        private const val NOTE_LIMIT = "note_limit"
        private const val PREVIEW_LIMIT = 8_000

        fun create(
            receipt: Boolean,
            text: String,
            amount: String,
            note: String,
            suggestedAmount: Long?,
            noteLimit: Int
        ) = QuickInputReviewDialog().apply {
            arguments = Bundle().apply {
                putBoolean(RECEIPT, receipt)
                putString(TEXT, if (text.length <= PREVIEW_LIMIT) text else text.take(PREVIEW_LIMIT) + "…")
                putString(AMOUNT, (suggestedAmount ?: VndAmount.parse(amount))?.let(VndAmount::format))
                putString(NOTE, note)
                putBoolean(HAS_AMOUNT, suggestedAmount != null)
                putInt(NOTE_LIMIT, noteLimit)
            }
        }
    }
}
