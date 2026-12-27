package com.nhom9.quanlychitieu

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nhom9.quanlychitieu.ui.transaction.AddTransactionActivity
import com.nhom9.quanlychitieu.ui.transaction.QuickInputReviewDialog
import com.nhom9.quanlychitieu.ui.transaction.ReceiptScanViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class QuickInputUiTest {
    @Test
    fun scannedReceiptSuggestsEditableFieldsWithoutSavingTransfer() {
        IsolatedTransactionTest().use { fixture ->
            val directory = File(fixture.context.cacheDir, "receipts").apply { mkdirs() }
            val photo = File.createTempFile("receipt-test-", ".png", directory)
            try {
                val receipt = Bitmap.createBitmap(900, 360, Bitmap.Config.ARGB_8888)
                Canvas(receipt).apply {
                    drawColor(Color.WHITE)
                    val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 66f }
                    drawText("TEST RECEIPT", 40f, 110f, ink)
                    drawText("TOTAL: 55000", 40f, 235f, ink)
                }
                photo.outputStream().use { assertTrue(receipt.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                receipt.recycle()
                val intent = Intent(fixture.context, AddTransactionActivity::class.java).putExtra("type", 2)
                ActivityScenario.launch<AddTransactionActivity>(intent).use { scenario ->
                    scenario.onActivity {
                        assertTrue(it.findViewById<View>(R.id.btnMic).isEnabled)
                        it.findViewById<EditText>(R.id.edtAmount).setText("10.000")
                        it.findViewById<EditText>(R.id.edtNote).setText("Ghi chú gốc")
                        assertTrue(it.findViewById<View>(R.id.btnScanReceipt).performClick())
                    }
                    onView(withText(R.string.quick_input_pick_photo)).check(matches(isDisplayed()))
                    onView(withText(R.string.quick_input_take_photo)).check(matches(isDisplayed()))
                    pressBack()
                    val processed = CountDownLatch(1)
                    scenario.onActivity { activity ->
                        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", photo)
                        val scanner = ViewModelProvider(activity)[ReceiptScanViewModel::class.java]
                        scanner.recognize(uri, photo)
                        scanner.state.observe(activity) {
                            if (it == ReceiptScanViewModel.State.Idle) processed.countDown()
                        }
                    }
                    assertTrue("Receipt recognition did not finish", processed.await(30, TimeUnit.SECONDS))
                    scenario.onActivity { activity ->
                        assertEquals("10.000", activity.findViewById<EditText>(R.id.edtAmount).text.toString())
                        val review = activity.supportFragmentManager
                            .findFragmentByTag(QuickInputReviewDialog.TAG) as QuickInputReviewDialog
                        val dialog = review.requireDialog() as AlertDialog
                        val amount = dialog.findViewById<EditText>(R.id.edtQuickInputAmount)!!
                        assertEquals("55.000", amount.text.toString())
                        amount.setText("67000")
                        dialog.findViewById<EditText>(R.id.edtQuickInputNote)!!.setText("Đã kiểm tra hóa đơn")
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
                        assertEquals("67.000", activity.findViewById<EditText>(R.id.edtAmount).text.toString())
                        assertEquals("Đã kiểm tra hóa đơn",
                            activity.findViewById<EditText>(R.id.edtNote).text.toString())
                        assertTrue(activity.findViewById<View>(R.id.btnTypeTransfer).isSelected)
                        assertFalse(activity.isFinishing)
                    }
                }
                assertFalse("Temporary receipt photo should be removed", photo.exists())
                fixture.awaitLocalWork()
                assertTrue(fixture.withStore { it.all().isEmpty() })
            } finally {
                photo.delete()
            }
        }
    }
}
