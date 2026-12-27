package com.nhom9.quanlychitieu.data

import com.nhom9.quanlychitieu.model.Category
import com.nhom9.quanlychitieu.model.SavedTransaction
import com.nhom9.quanlychitieu.model.TransactionType
import com.nhom9.quanlychitieu.model.Wallet
import java.util.Calendar
import java.util.TimeZone

/** Dữ liệu giao dịch mẫu chỉ dùng trong bản Debug để kiểm thử nhanh trên giao diện. */
internal object DebugSampleTransactions {

    private enum class WalletRole { CASH, BANK, EWALLET }

    private data class Spec(
        val id: String,
        val type: TransactionType,
        val category: String,
        val note: String,
        val amount: Long,
        val walletRole: WalletRole,
        val daysAgo: Int,
        val hour: Int,
        val minute: Int
    )

    private val specs = listOf(
        // Ăn uống
        Spec("sample_cb_e01", TransactionType.EXPENSE, "Ăn uống", "Cà phê sữa đá Highlands buổi sáng", 45_000L, WalletRole.EWALLET, 1, 8, 15),
        Spec("sample_cb_e02", TransactionType.EXPENSE, "Ăn uống", "Phở bò tái chín ăn sáng", 55_000L, WalletRole.CASH, 2, 7, 30),
        Spec("sample_cb_e03", TransactionType.EXPENSE, "Ăn uống", "Cơm trưa văn phòng với đồng nghiệp", 65_000L, WalletRole.EWALLET, 3, 12, 10),
        Spec("sample_cb_e04", TransactionType.EXPENSE, "Ăn uống", "Trà sữa Phúc Long trân châu", 58_000L, WalletRole.EWALLET, 4, 15, 20),
        Spec("sample_cb_e05", TransactionType.EXPENSE, "Ăn uống", "Bún chả Hà Nội và trà đá", 60_000L, WalletRole.CASH, 5, 12, 25),
        Spec("sample_cb_e06", TransactionType.EXPENSE, "Ăn uống", "Đi ăn lẩu Kichi Kichi cuối tuần", 380_000L, WalletRole.BANK, 8, 19, 30),
        Spec("sample_cb_e07", TransactionType.EXPENSE, "Ăn uống", "Cà phê đen đá trước giờ làm", 35_000L, WalletRole.EWALLET, 9, 8, 0),

        // Mua sắm
        Spec("sample_cb_e08", TransactionType.EXPENSE, "Mua sắm", "Đặt hàng Shopee đồ gia dụng nhà bếp", 240_000L, WalletRole.EWALLET, 2, 21, 10),
        Spec("sample_cb_e09", TransactionType.EXPENSE, "Mua sắm", "Mua áo thun và quần jeans Uniqlo", 690_000L, WalletRole.BANK, 6, 16, 40),
        Spec("sample_cb_e10", TransactionType.EXPENSE, "Mua sắm", "Siêu thị Co.opmart mua đồ dùng cá nhân", 310_000L, WalletRole.BANK, 9, 18, 15),
        Spec("sample_cb_e11", TransactionType.EXPENSE, "Mua sắm", "Đặt Lazada tai nghe bluetooth", 450_000L, WalletRole.EWALLET, 11, 20, 5),

        // Di chuyển
        Spec("sample_cb_e12", TransactionType.EXPENSE, "Di chuyển", "Đổ xăng xe máy Petrolimex", 70_000L, WalletRole.CASH, 1, 7, 50),
        Spec("sample_cb_e13", TransactionType.EXPENSE, "Di chuyển", "Đặt GrabBike đi làm giờ cao điểm", 38_000L, WalletRole.EWALLET, 3, 8, 5),
        Spec("sample_cb_e14", TransactionType.EXPENSE, "Di chuyển", "Đóng tiền gửi xe tháng chung cư", 150_000L, WalletRole.BANK, 4, 9, 0),
        Spec("sample_cb_e15", TransactionType.EXPENSE, "Di chuyển", "Đặt xe Be về quê cuối tuần", 220_000L, WalletRole.EWALLET, 10, 17, 30),
        Spec("sample_cb_e16", TransactionType.EXPENSE, "Di chuyển", "Bảo dưỡng thay nhớt xe máy", 180_000L, WalletRole.CASH, 12, 10, 15),

        // Hóa đơn
        Spec("sample_cb_e17", TransactionType.EXPENSE, "Hóa đơn", "Đóng tiền điện EVN tháng này", 620_000L, WalletRole.BANK, 5, 10, 0),
        Spec("sample_cb_e18", TransactionType.EXPENSE, "Hóa đơn", "Thanh toán tiền nước sinh hoạt", 145_000L, WalletRole.BANK, 5, 10, 5),
        Spec("sample_cb_e19", TransactionType.EXPENSE, "Hóa đơn", "Đóng cước internet cáp quang FPT", 250_000L, WalletRole.BANK, 6, 9, 30),
        Spec("sample_cb_e20", TransactionType.EXPENSE, "Hóa đơn", "Chuyển tiền thuê phòng trọ hàng tháng", 4_200_000L, WalletRole.BANK, 14, 9, 0),

        // Giải trí
        Spec("sample_cb_e21", TransactionType.EXPENSE, "Giải trí", "Mua vé xem phim CGV tối thứ bảy", 190_000L, WalletRole.EWALLET, 7, 20, 0),
        Spec("sample_cb_e22", TransactionType.EXPENSE, "Giải trí", "Gia hạn gói Spotify Premium hàng tháng", 59_000L, WalletRole.EWALLET, 3, 21, 0),
        Spec("sample_cb_e23", TransactionType.EXPENSE, "Giải trí", "Mua game giảm giá trên Steam", 320_000L, WalletRole.BANK, 9, 22, 15),
        Spec("sample_cb_e24", TransactionType.EXPENSE, "Giải trí", "Chơi bowling cùng nhóm bạn", 260_000L, WalletRole.CASH, 13, 19, 45),

        // Sức khỏe
        Spec("sample_cb_e25", TransactionType.EXPENSE, "Sức khỏe", "Mua thuốc cảm cúm tại nhà thuốc Long Châu", 135_000L, WalletRole.CASH, 4, 18, 30),
        Spec("sample_cb_e26", TransactionType.EXPENSE, "Sức khỏe", "Khám nha khoa cạo vôi răng định kỳ", 450_000L, WalletRole.BANK, 7, 9, 30),
        Spec("sample_cb_e27", TransactionType.EXPENSE, "Sức khỏe", "Đóng phí tập gym phòng California", 800_000L, WalletRole.BANK, 2, 17, 50),
        Spec("sample_cb_e28", TransactionType.EXPENSE, "Sức khỏe", "Mua vitamin C và thực phẩm chức năng", 290_000L, WalletRole.EWALLET, 13, 14, 20),

        // Giáo dục
        Spec("sample_cb_e29", TransactionType.EXPENSE, "Giáo dục", "Mua sách lập trình Kotlin và Android", 340_000L, WalletRole.BANK, 3, 15, 0),
        Spec("sample_cb_e30", TransactionType.EXPENSE, "Giáo dục", "Đăng ký khóa học Udemy Jetpack Compose", 299_000L, WalletRole.BANK, 6, 20, 30),
        Spec("sample_cb_e31", TransactionType.EXPENSE, "Giáo dục", "Mua tài liệu ôn thi chứng chỉ TOEIC", 180_000L, WalletRole.CASH, 10, 14, 0),
        Spec("sample_cb_e32", TransactionType.EXPENSE, "Giáo dục", "Đóng học phí lớp tiếng Anh giao tiếp", 1_500_000L, WalletRole.BANK, 12, 18, 0),

        // Khác
        Spec("sample_cb_e33", TransactionType.EXPENSE, "Khác", "Mừng đám cưới bạn thân đại học", 1_000_000L, WalletRole.CASH, 8, 11, 30),
        Spec("sample_cb_e34", TransactionType.EXPENSE, "Khác", "Gửi quà sinh nhật mẹ", 1_200_000L, WalletRole.BANK, 13, 19, 0),
        Spec("sample_cb_e35", TransactionType.EXPENSE, "Khác", "Phí chuyển phát nhanh bưu phẩm", 42_000L, WalletRole.CASH, 15, 10, 40),

        // Thu nhập
        Spec("sample_cb_i01", TransactionType.INCOME, "Lương", "Nhận lương công ty tháng trước", 22_000_000L, WalletRole.BANK, 15, 9, 0),
        Spec("sample_cb_i02", TransactionType.INCOME, "Lương", "Lương chính thức tháng này", 22_000_000L, WalletRole.BANK, 1, 9, 0),
        Spec("sample_cb_i03", TransactionType.INCOME, "Thưởng", "Thưởng dự án hoàn thành sớm", 3_500_000L, WalletRole.BANK, 12, 16, 0),
        Spec("sample_cb_i04", TransactionType.INCOME, "Thưởng", "Thưởng nóng hiệu suất quý", 2_000_000L, WalletRole.BANK, 5, 15, 30),
        Spec("sample_cb_i05", TransactionType.INCOME, "Kinh doanh", "Bán hàng online phụ kiện điện thoại", 1_450_000L, WalletRole.EWALLET, 11, 19, 0),
        Spec("sample_cb_i06", TransactionType.INCOME, "Đầu tư", "Nhận cổ tức chứng khoán", 1_800_000L, WalletRole.BANK, 7, 10, 0),
        Spec("sample_cb_i07", TransactionType.INCOME, "Hoàn tiền", "Hoàn tiền thanh toán MoMo Shopee", 35_000L, WalletRole.EWALLET, 4, 20, 0),
        Spec("sample_cb_i08", TransactionType.INCOME, "Quà tặng", "Được tặng tiền mừng sinh nhật", 500_000L, WalletRole.CASH, 6, 19, 30)
    )

    fun build(
        wallets: List<Wallet>,
        nowMillis: Long = System.currentTimeMillis(),
        zone: TimeZone = TimeZone.getDefault()
    ): List<SavedTransaction> {
        if (wallets.isEmpty()) return emptyList()
        val cashWallet = findWallet(wallets, listOf("tiền mặt", "cash")) ?: wallets.first()
        val bankWallet = findWallet(wallets, listOf("ngân hàng", "bank", "techcombank", "vcb"))
            ?: wallets.getOrElse(1) { cashWallet }
        val ewallet = findWallet(wallets, listOf("momo", "ví điện tử", "zalopay", "wallet"))
            ?: wallets.last()

        return specs.map { spec ->
            val walletId = when (spec.walletRole) {
                WalletRole.CASH -> cashWallet.id
                WalletRole.BANK -> bankWallet.id
                WalletRole.EWALLET -> ewallet.id
            }
            val timestamp = Calendar.getInstance(zone).apply {
                timeInMillis = nowMillis
                add(Calendar.DAY_OF_MONTH, -spec.daysAgo)
                set(Calendar.HOUR_OF_DAY, spec.hour)
                set(Calendar.MINUTE, spec.minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis

            SavedTransaction(
                id = spec.id,
                amount = spec.amount,
                type = spec.type,
                category = spec.category,
                note = spec.note,
                sourceWallet = walletId,
                destinationWallet = null,
                occurredAt = timestamp,
                excludeFromBudget = false,
                categoryId = Category.fromName(spec.category).id
            )
        }
    }

    private fun findWallet(wallets: List<Wallet>, keywords: List<String>): Wallet? =
        wallets.firstOrNull { wallet ->
            keywords.any { kw -> wallet.name.contains(kw, ignoreCase = true) }
        }
}
