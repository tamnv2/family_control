# Family Control

Ứng dụng hỗ trợ phụ huynh quản lý thời gian sử dụng thiết bị gia đình. Windows Rust + Android Kotlin (API 29+).

**Trạng thái:** chưa đạt release gate 1.0.0. Không sử dụng như một hệ thống quản lý hoàn chỉnh.

## Phạm vi Revision 2
- Wi-Fi/LAN nội bộ, ghép nối xác nhận tại APK, xác thực mật mã, không cloud hay Internet runtime.
- Biệt danh theo UUID, lịch sử mặc định 30 ngày và đồng bộ mặc định 15 phút; chính sách mất mạng riêng theo thiết bị.
- Thống kê có sự đồng ý, giới hạn ứng dụng chỉ cảnh báo, dữ liệu Wi-Fi/mobile chỉ đồng bộ qua LAN. Không xuất báo cáo.
- PIN phụ huynh riêng; đường mở khẩn cấp tại APK độc lập mạng; luôn cho phép dừng/gỡ qua Android.
- Chủ đề hệ thống sáng/tối, ưu tiên usage → ổn định → tốc độ.
- Không ngụy trang, không thu thập nội dung cá nhân, không chống gỡ, không root/ADB.

## Hiện trạng
EXE/APK native đã được build trên CI. Android có ID/biệt danh, thông tin phần cứng/pin, và mã đọc thống kê cục bộ theo yêu cầu, có đồng ý và quyền hệ thống. Không đọc nền, không truyền thống kê ra mạng. Có lưu tổng hợp theo ngày theo lựa chọn và giới hạn ứng dụng cục bộ, cảnh báo khi người dùng chủ động đọc thống kê. Core xác thực mã mở tại chỗ có kiểm thử đơn vị nhưng chưa tích hợp lớp cảnh báo.
Đã bổ sung PIN phụ huynh, nhắc nghỉ ngơi cục bộ (đếm ngược, lịch hằng ngày có thể hủy) và phiên LAN có xác nhận tại APK để gửi một lệnh nhắc nghỉ ngơi hoặc một lịch hằng ngày, dùng TLS và mã phiên ngẫu nhiên. Windows ghi nhớ biệt danh và chứng chỉ đã xác thực, không lưu mã phiên. Không có lớp phủ chặn hệ điều hành, không giám sát bí mật hoặc đồng bộ dữ liệu hoạt động từ xa. Lịch tự động là nhắc nghỉ ngơi có thể hủy. Chưa kiểm thử LAN trên thiết bị thật. Xem docs/LAN_REMINDER.md và docs/RELEASE_GATE.md.

## Phát hành
Chỉ phát hành khi tích hợp EXE/APK thực tế, kiểm thử thiết bị thật, xác thực LAN, fail-safe, quyền riêng tư, profiling và ký APK release đều đạt. Không dùng bản debug để gắn tag chính thức. Không đưa khóa ký hoặc dữ liệu gia đình lên repo.

Phát triển hệ thống bởi tamnv2.

## Ghép nối LAN RC4
Xem [luồng ghép nối tự động](docs/LAN_PAIRING_RC4.md). Thay thế thao tác nhập địa chỉ, chứng chỉ và mã phiên bằng tìm thiết bị cùng Wi-Fi, xác nhận một lần và tự xác thực lại khi ứng dụng mở. Chưa kiểm thử thực tế.
