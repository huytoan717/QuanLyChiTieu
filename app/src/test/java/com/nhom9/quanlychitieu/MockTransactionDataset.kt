package com.nhom9.quanlychitieu

import com.nhom9.quanlychitieu.model.Category
import com.nhom9.quanlychitieu.model.SavedTransaction
import com.nhom9.quanlychitieu.model.TransactionType
import java.util.Calendar
import java.util.TimeZone

/**
 * Dữ liệu giao dịch giả lập theo hành vi chi tiêu cá nhân thực tế tại Việt Nam
 * dùng để huấn luyện và đánh giá mô hình Content-based Filtering.
 */
object MockTransactionDataset {
    val zone: TimeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")

    data class HoldoutCase(
        val type: TransactionType,
        val note: String,
        val amount: Long,
        val occurredAt: Long,
        val expectedCategory: String,
        val expectedWallet: String? = null
    )

    fun trainingTransactions(): List<SavedTransaction> = listOf(
        // --- Ăn uống ---
        tx("e01", TransactionType.EXPENSE, "Ăn uống", "Cà phê sữa đá Highlands buổi sáng", 45_000L, "MoMo", at(2026, 11, 1, 8, 15)),
        tx("e02", TransactionType.EXPENSE, "Ăn uống", "Phở bò tái chín ăn sáng", 55_000L, "Tiền mặt", at(2026, 11, 2, 7, 30)),
        tx("e03", TransactionType.EXPENSE, "Ăn uống", "Cơm trưa văn phòng với đồng nghiệp", 65_000L, "MoMo", at(2026, 11, 3, 12, 10)),
        tx("e04", TransactionType.EXPENSE, "Ăn uống", "Trà sữa Phúc Long trân châu", 58_000L, "MoMo", at(2026, 11, 4, 15, 20)),
        tx("e05", TransactionType.EXPENSE, "Ăn uống", "Bún chả Hà Nội và trà đá", 60_000L, "Tiền mặt", at(2026, 11, 5, 12, 25)),
        tx("e06", TransactionType.EXPENSE, "Ăn uống", "Đi ăn lẩu Kichi Kichi cuối tuần", 380_000L, "Techcombank", at(2026, 11, 8, 19, 30)),
        tx("e06b", TransactionType.EXPENSE, "Ăn uống", "Cà phê đen đá trước giờ làm", 35_000L, "MoMo", at(2026, 11, 10, 8, 0)),

        // --- Mua sắm ---
        tx("e07", TransactionType.EXPENSE, "Mua sắm", "Đặt hàng Shopee đồ gia dụng nhà bếp", 240_000L, "MoMo", at(2026, 11, 2, 21, 10)),
        tx("e08", TransactionType.EXPENSE, "Mua sắm", "Mua áo thun và quần jeans Uniqlo", 690_000L, "Techcombank", at(2026, 11, 6, 16, 40)),
        tx("e09", TransactionType.EXPENSE, "Mua sắm", "Siêu thị Co.opmart mua đồ dùng cá nhân", 310_000L, "Techcombank", at(2026, 11, 9, 18, 15)),
        tx("e10", TransactionType.EXPENSE, "Mua sắm", "Đặt Lazada tai nghe bluetooth", 450_000L, "MoMo", at(2026, 11, 11, 20, 5)),

        // --- Di chuyển ---
        tx("e11", TransactionType.EXPENSE, "Di chuyển", "Đổ xăng xe máy Petrolimex", 70_000L, "Tiền mặt", at(2026, 11, 1, 7, 50)),
        tx("e12", TransactionType.EXPENSE, "Di chuyển", "Đặt GrabBike đi làm giờ cao điểm", 38_000L, "MoMo", at(2026, 11, 3, 8, 5)),
        tx("e13", TransactionType.EXPENSE, "Di chuyển", "Đóng tiền gửi xe tháng chung cư", 150_000L, "Techcombank", at(2026, 11, 4, 9, 0)),
        tx("e14", TransactionType.EXPENSE, "Di chuyển", "Đặt xe Be về quê cuối tuần", 220_000L, "MoMo", at(2026, 11, 10, 17, 30)),
        tx("e15", TransactionType.EXPENSE, "Di chuyển", "Bảo dưỡng thay nhớt xe máy", 180_000L, "Tiền mặt", at(2026, 11, 12, 10, 15)),

        // --- Hóa đơn ---
        tx("e16", TransactionType.EXPENSE, "Hóa đơn", "Đóng tiền điện EVN tháng 11", 620_000L, "Techcombank", at(2026, 11, 5, 10, 0)),
        tx("e17", TransactionType.EXPENSE, "Hóa đơn", "Thanh toán tiền nước sinh hoạt", 145_000L, "Techcombank", at(2026, 11, 5, 10, 5)),
        tx("e18", TransactionType.EXPENSE, "Hóa đơn", "Đóng cước internet cáp quang FPT", 250_000L, "Techcombank", at(2026, 11, 6, 9, 30)),
        tx("e19", TransactionType.EXPENSE, "Hóa đơn", "Chuyển tiền thuê phòng trọ hàng tháng", 4_200_000L, "Techcombank", at(2026, 11, 1, 9, 0)),

        // --- Giải trí ---
        tx("e20", TransactionType.EXPENSE, "Giải trí", "Mua vé xem phim CGV tối thứ bảy", 190_000L, "MoMo", at(2026, 11, 7, 20, 0)),
        tx("e21", TransactionType.EXPENSE, "Giải trí", "Gia hạn gói Spotify Premium hàng tháng", 59_000L, "MoMo", at(2026, 11, 3, 21, 0)),
        tx("e22", TransactionType.EXPENSE, "Giải trí", "Mua game giảm giá trên Steam", 320_000L, "Techcombank", at(2026, 11, 9, 22, 15)),
        tx("e23", TransactionType.EXPENSE, "Giải trí", "Chơi bowling cùng nhóm bạn", 260_000L, "Tiền mặt", at(2026, 11, 14, 19, 45)),

        // --- Sức khỏe ---
        tx("e24", TransactionType.EXPENSE, "Sức khỏe", "Mua thuốc cảm cúm tại nhà thuốc Long Châu", 135_000L, "Tiền mặt", at(2026, 11, 4, 18, 30)),
        tx("e25", TransactionType.EXPENSE, "Sức khỏe", "Khám nha khoa cạo vôi răng định kỳ", 450_000L, "Techcombank", at(2026, 11, 7, 9, 30)),
        tx("e26", TransactionType.EXPENSE, "Sức khỏe", "Đóng phí tập gym phòng California", 800_000L, "Techcombank", at(2026, 11, 2, 17, 50)),
        tx("e27", TransactionType.EXPENSE, "Sức khỏe", "Mua vitamin C và thực phẩm chức năng", 290_000L, "MoMo", at(2026, 11, 13, 14, 20)),

        // --- Giáo dục ---
        tx("e28", TransactionType.EXPENSE, "Giáo dục", "Mua sách lập trình Kotlin và Android", 340_000L, "Techcombank", at(2026, 11, 3, 15, 0)),
        tx("e29", TransactionType.EXPENSE, "Giáo dục", "Đăng ký khóa học Udemy Jetpack Compose", 299_000L, "Techcombank", at(2026, 11, 6, 20, 30)),
        tx("e30", TransactionType.EXPENSE, "Giáo dục", "Mua tài liệu ôn thi chứng chỉ TOEIC", 180_000L, "Tiền mặt", at(2026, 11, 10, 14, 0)),
        tx("e31", TransactionType.EXPENSE, "Giáo dục", "Đóng học phí lớp tiếng Anh giao tiếp", 1_500_000L, "Techcombank", at(2026, 11, 12, 18, 0)),

        // --- Khác ---
        tx("e32", TransactionType.EXPENSE, "Khác", "Mừng đám cưới bạn thân đại học", 1_000_000L, "Tiền mặt", at(2026, 11, 8, 11, 30)),
        tx("e33", TransactionType.EXPENSE, "Khác", "Gửi quà sinh nhật mẹ", 1_200_000L, "Techcombank", at(2026, 11, 13, 19, 0)),
        tx("e34", TransactionType.EXPENSE, "Khác", "Phí chuyển phát nhanh bưu phẩm", 42_000L, "Tiền mặt", at(2026, 11, 15, 10, 40)),

        // --- Thu nhập ---
        tx("i01", TransactionType.INCOME, "Lương", "Nhận lương công ty tháng 10", 22_000_000L, "Techcombank", at(2026, 11, 5, 9, 0)),
        tx("i02", TransactionType.INCOME, "Lương", "Lương chính thức tháng 11", 22_000_000L, "Techcombank", at(2026, 11, 30, 9, 0)),
        tx("i03", TransactionType.INCOME, "Thưởng", "Thưởng dự án hoàn thành sớm", 3_500_000L, "Techcombank", at(2026, 11, 12, 16, 0)),
        tx("i04", TransactionType.INCOME, "Thưởng", "Thưởng nóng hiệu suất quý", 2_000_000L, "Techcombank", at(2026, 11, 20, 15, 30)),
        tx("i05", TransactionType.INCOME, "Kinh doanh", "Bán hàng online phụ kiện điện thoại", 1_450_000L, "MoMo", at(2026, 11, 14, 19, 0)),
        tx("i06", TransactionType.INCOME, "Đầu tư", "Nhận cổ tức chứng khoán tháng 11", 1_800_000L, "Techcombank", at(2026, 11, 18, 10, 0)),
        tx("i07", TransactionType.INCOME, "Hoàn tiền", "Hoàn tiền thanh toán MoMo Shopee", 35_000L, "MoMo", at(2026, 11, 15, 20, 0)),
        tx("i08", TransactionType.INCOME, "Quà tặng", "Được tặng tiền mừng sinh nhật", 500_000L, "Tiền mặt", at(2026, 11, 22, 19, 30)),

        // --- Chuyển khoản (nhiễu, mô hình phải bỏ qua) ---
        tx("t01", TransactionType.TRANSFER, "Chuyển khoản", "Nạp tiền vào ví MoMo", 1_000_000L, "Techcombank", at(2026, 11, 2, 9, 0), destination = "MoMo")
    )

    fun holdoutCases(): List<HoldoutCase> = listOf(
        HoldoutCase(TransactionType.EXPENSE, "Uống cà phê sáng Highlands", 49_000L, at(2026, 11, 25, 8, 20), "Ăn uống", "MoMo"),
        HoldoutCase(TransactionType.EXPENSE, "Ăn cơm trưa cùng đồng nghiệp", 55_000L, at(2026, 11, 25, 12, 15), "Ăn uống", "MoMo"),
        HoldoutCase(TransactionType.EXPENSE, "Trà sữa buổi chiều", 52_000L, at(2026, 11, 26, 15, 10), "Ăn uống", "MoMo"),
        HoldoutCase(TransactionType.EXPENSE, "Mua đồ gia dụng trên Shopee", 195_000L, at(2026, 11, 26, 20, 45), "Mua sắm", "MoMo"),
        HoldoutCase(TransactionType.EXPENSE, "Đi siêu thị Co.opmart mua đồ", 280_000L, at(2026, 11, 27, 18, 0), "Mua sắm", "Techcombank"),
        HoldoutCase(TransactionType.EXPENSE, "Đổ xăng xe máy buổi sáng", 65_000L, at(2026, 11, 27, 7, 45), "Di chuyển", "Tiền mặt"),
        HoldoutCase(TransactionType.EXPENSE, "Đặt GrabBike đi làm", 35_000L, at(2026, 11, 28, 8, 10), "Di chuyển", "MoMo"),
        HoldoutCase(TransactionType.EXPENSE, "Đóng tiền điện EVN", 590_000L, at(2026, 11, 28, 10, 0), "Hóa đơn", "Techcombank"),
        HoldoutCase(TransactionType.EXPENSE, "Thanh toán cước internet FPT", 250_000L, at(2026, 11, 28, 9, 20), "Hóa đơn", "Techcombank"),
        HoldoutCase(TransactionType.EXPENSE, "Mua vé xem phim CGV cuối tuần", 210_000L, at(2026, 11, 29, 19, 30), "Giải trí", "MoMo"),
        HoldoutCase(TransactionType.EXPENSE, "Gia hạn Spotify Premium", 59_000L, at(2026, 11, 29, 21, 15), "Giải trí", "MoMo"),
        HoldoutCase(TransactionType.EXPENSE, "Mua thuốc tại nhà thuốc Long Châu", 120_000L, at(2026, 11, 29, 18, 20), "Sức khỏe", "Tiền mặt"),
        HoldoutCase(TransactionType.EXPENSE, "Đóng phí tập gym tháng mới", 800_000L, at(2026, 11, 30, 17, 40), "Sức khỏe", "Techcombank"),
        HoldoutCase(TransactionType.EXPENSE, "Mua sách lập trình Android", 310_000L, at(2026, 11, 30, 15, 0), "Giáo dục", "Techcombank"),
        HoldoutCase(TransactionType.EXPENSE, "Gửi quà sinh nhật bạn", 500_000L, at(2026, 11, 30, 18, 45), "Khác"),
        HoldoutCase(TransactionType.INCOME, "Nhận lương tháng 12 từ công ty", 22_000_000L, at(2026, 12, 5, 9, 0), "Lương", "Techcombank"),
        HoldoutCase(TransactionType.INCOME, "Thưởng hoàn thành dự án", 4_000_000L, at(2026, 12, 10, 16, 0), "Thưởng", "Techcombank"),
        HoldoutCase(TransactionType.INCOME, "Hoàn tiền Shopee qua MoMo", 25_000L, at(2026, 12, 11, 20, 0), "Hoàn tiền", "MoMo")
    )

    private fun tx(
        id: String,
        type: TransactionType,
        category: String,
        note: String,
        amount: Long,
        sourceWallet: String,
        occurredAt: Long,
        destination: String? = null
    ) = SavedTransaction(
        id = id,
        amount = amount,
        type = type,
        category = category,
        note = note,
        sourceWallet = sourceWallet,
        destinationWallet = destination,
        occurredAt = occurredAt,
        excludeFromBudget = false,
        categoryId = Category.fromName(category).id
    )

    fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance(zone).apply {
            clear()
            set(year, month - 1, day, hour, minute, 0)
        }.timeInMillis
}
