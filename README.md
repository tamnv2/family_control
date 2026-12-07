# Family Control

Ứng dụng hỗ trợ phụ huynh quản lý thời gian sử dụng thiết bị gia đình. Windows Rust + Android Kotlin (API 29+).

**Trạng thái:** đang phát triển, chưa có EXE/APK chính thức. Không sử dụng repository này như một sản phẩm đã kiểm thử.

## Phạm vi Revision 2
- Wi-Fi/LAN nội bộ, ghép nối xác nhận tại APK, xác thực mật mã, không cloud hay Internet runtime.
- Biệt danh theo UUID, lịch sử mặc định 30 ngày và đồng bộ mặc định 15 phút; chính sách mất mạng riêng theo thiết bị.
- Thống kê có sự đồng ý, giới hạn ứng dụng chỉ cảnh báo, dữ liệu Wi-Fi/mobile chỉ đồng bộ qua LAN. Không xuất báo cáo.
- PIN phụ huynh riêng; đường mở khẩn cấp tại APK độc lập mạng; luôn cho phép dừng/gỡ qua Android.
- Chủ đề hệ thống sáng/tối, ưu tiên usage → ổn định → tốc độ.
- Không ngụy trang, không thu thập nội dung cá nhân, không chống gỡ, không root/ADB.

## Phát hành
Chỉ phát hành khi tích hợp EXE/APK thực tế, kiểm thử thiết bị thật, xác thực LAN, fail-safe, quyền riêng tư, profiling và ký APK release đều đạt. Không dùng bản debug để gắn tag chính thức. Không đưa khóa ký hoặc dữ liệu gia đình lên repo.

## Mã nguồn hiện tại
Core kiểm thử độc lập: chính sách Windows, mã mở khẩn cấp Kotlin, giới hạn nhập và thời hạn hữu hạn. Chưa có transport, GUI native hoặc ứng dụng cài đặt hoàn chỉnh. CI chỉ kiểm tra core, không tạo release.

Phát triển hệ thống bởi tamnv2.
