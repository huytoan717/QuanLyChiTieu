# Quản Lý Chi Tiêu

Dự án Android quản lý chi tiêu, viết bằng Kotlin với giao diện Android Views/XML. Mã nguồn gồm các phần giao dịch, ví, ngân sách và báo cáo; sử dụng SQLite và Firebase.

## Chức năng

- Đăng ký, đăng nhập, đăng xuất, quên/đổi mật khẩu và sửa họ tên bằng Firebase Authentication.
- Thêm, xem, sửa, xóa, lọc giao dịch; thu, chi, chuyển ví và cảnh báo hạn mức.
- Quản lý ví và số dư thực từ số dư ban đầu cùng các giao dịch.
- Ngân sách theo danh mục; mục tiêu tiết kiệm, nạp/rút và ghi nhận định kỳ khi mở lại ứng dụng. Tiền mục tiêu được theo dõi riêng, không tự trừ ví.
- Phân tích tuần/tháng/năm từ dữ liệu thật, chia sẻ và xuất CSV, Excel, PDF.
- Nhập giọng nói qua ứng dụng nhận dạng trên thiết bị; đọc hóa đơn từ ảnh/chụp ảnh bằng ML Kit và duyệt kết quả trước khi lưu.
- Giao diện sáng/tối, tiếng Việt/Anh, định dạng VNĐ, công cụ quy đổi theo tỷ giá tự nhập, khóa ứng dụng bằng bảo mật thiết bị và thông báo trong app.
- Giao dịch, ví, ngân sách, mục tiêu và hạn mức được lưu trên thiết bị và tự đồng bộ qua Firestore theo tài khoản. Thay đổi khi mất mạng sẽ được gửi khi có kết nối. Đăng nhập cùng tài khoản trên máy khác để nhận dữ liệu. Xem trạng thái tại **Tài khoản → Đồng bộ dữ liệu**.

## Chạy dự án

1. Mở thư mục dự án bằng Android Studio.
2. Cài Android SDK Platform 37. Dự án hỗ trợ thiết bị từ Android API 24.
3. Dùng JDK 21 cho Gradle, theo `gradle/gradle-daemon-jvm.properties`.
4. Thêm ứng dụng Android có package `com.nhom9.quanlychitieu` vào dự án Firebase của bạn, tải `google-services.json` và đặt vào thư mục `app/`. Thiết lập Authentication, Cloud Firestore và quyền truy cập phù hợp với môi trường của bạn.
5. Đồng bộ Gradle và chạy cấu hình `app` trên thiết bị hoặc máy ảo.

`local.properties` chứa đường dẫn Android SDK trên từng máy và có thể được Android Studio tạo tự động. Cấu hình Firebase, tệp ký ứng dụng, cache và bản build được giữ ngoài Git. Các tệp đang có trên máy gốc vẫn được giữ nguyên.

## Build và kiểm thử

Tại thư mục gốc trên Windows:

```powershell
rtk proxy .\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

Kiểm thử giao diện cần thiết bị thử riêng và Firebase Emulator (Auth cổng 9099, Firestore cổng 8080). Runner kiểm thử tự chọn Emulator; bản app thông thường dùng Firebase thật. Chuyển tiếp hai cổng trên thiết bị thử trước khi chạy:

```powershell
rtk proxy adb -s emulator-5556 reverse tcp:9099 tcp:9099
rtk proxy adb -s emulator-5556 reverse tcp:8080 tcp:8080
rtk proxy .\gradlew.bat :app:connectedDebugAndroidTest
```

## Cấu trúc

- `app/src/main/java/com/nhom9/quanlychitieu/`: giao diện, model và lớp dữ liệu.
- `app/src/main/res/`: layout, chuỗi hiển thị và tài nguyên.
- `app/src/test/`: kiểm thử đơn vị.
- `app/src/androidTest/`: kiểm thử trên thiết bị.
- `docs/`: ghi chú triển khai và kiểm chứng.
- `firestore.rules`: quyền dữ liệu theo tài khoản, đã kiểm tra trên Emulator và Firebase thật.

Các bản báo cáo Word, ảnh chụp phục vụ báo cáo, tệp nén dự án và thư mục `outputs/` là kết quả tạo trên máy, không nằm trong repository mã nguồn.
