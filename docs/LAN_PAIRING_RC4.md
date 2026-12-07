# LAN ghép nối — RC4

- APK bật LAN một lần sau giải thích quyền. Khi mở ứng dụng, APK tự phản hồi tìm kiếm UDP nội bộ. EXE tự tìm mỗi 10 giây, địa chỉ được cập nhật theo mạng, không nhập tay IP, cổng hoặc chứng chỉ.
- EXE chọn Kết nối, hai màn hình hiển thị cùng mã so sánh 12 ký tự. Người dùng kiểm tra mã và xác nhận trên APK. Không nhập mã qua bàn phím.
- TLS ghim chứng chỉ và xác minh mã so sánh lần đầu. Khóa ghép nối ngẫu nhiên 256-bit được lưu riêng tại APK và bảo vệ bằng Windows DPAPI tại EXE. Khóa không nằm trong thông báo discovery. EXE tự xác thực lại khi tìm thấy thiết bị; không gửi lệnh nhắc cũ.
- EXE thiết lập PIN phụ huynh 6–12 chữ số trước lần đầu ghép nối. Hủy ghép nối từ EXE phải nhập PIN, khi APK trực tuyến thì gửi yêu cầu hủy có xác thực; chỉ báo thành công khi nhận ACK. Sai 3 lần tạm ngừng 5 phút trong phiên ứng dụng.
- APK có quyền tắt LAN, thu hồi ghép nối tại chỗ hoặc gỡ app. Hủy ghép nối sẽ hủy cả nhắc nghỉ hiện có trên APK. Xóa ghi nhớ ngoại tuyến chỉ xóa khóa của EXE, không xác nhận đã thu hồi từ xa.
- Giới hạn: APK chỉ lắng nghe khi ứng dụng mở (không phải foreground service). Lịch đã đặt vẫn chạy độc lập. Wi-Fi khách hoặc firewall chặn UDP/TCP có thể khiến thiết bị không tìm thấy nhau. Chỉ một EXE được ghép với mỗi APK; EXE có thể ghi nhớ nhiều APK. Thống kê chỉ cục bộ. Chưa kiểm thử ghép nối trên thiết bị thật; chưa phát hành stable.
