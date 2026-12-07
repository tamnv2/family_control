# Family Control — kiểm thử thiết bị thật

Chỉ sử dụng thiết bị thuộc quyền quản lý của gia đình và có sự biết rõ. Tải cặp artifact ứng viên từ cùng một workflow run; đối chiếu SHA-256 trong mỗi gói. EXE không có chữ ký Authenticode; APK không debug, được ký bằng khóa chủ dự án. Kiểm tra đúng tên phiên bản 1.0.0-rc.5. Không gửi mật khẩu, mã phiên, chứng chỉ thiết bị hay thông tin hoạt động cá nhân lên GitHub.

1. Windows 10/11 x64: mở EXE, kiểm tra bố cục và tiếng Việt, đổi sáng/tối/tự động, lưu và mở lại. Chọn thiết bị sau lần xác thực, đổi biệt danh, quên thiết bị.
2. Android 10+ (ít nhất Android 10 và một phiên bản Android mới nếu có): cài APK, mở app, kiểm tra model, RAM, pin, UUID, đổi tên và chủ đề sáng/tối. Đóng/mở lại, xác nhận dữ liệu cục bộ.
3. Cùng Wi-Fi: cấp quyền thông báo, mở phiên nhận nhắc một lần trên APK, nhập địa chỉ và hai mã trên EXE. Gửi nhắc sau 1 phút. Xác nhận ACK, kiểm tra thông báo thực tế và độ trễ. Nếu mạng khách chặn client-to-client, thử Wi-Fi gia đình.
4. Mở riêng phiên nhận lịch hằng ngày, gửi giờ gần hiện tại. Xác nhận APK ghi nhận và thông báo đến; hủy lịch và xác minh không còn nhắc. Kiểm tra nhắc hoạt động khi ngắt Wi-Fi sau khi đã đặt, kể cả EXE tắt. Lịch có thể trễ do Android; sau khởi động lại cần đặt lại.
5. Sai mã phiên/chứng chỉ, chọn nhầm loại phiên, chờ hết 120 giây, đóng dialog hoặc chuyển app, ngắt Wi-Fi và thử gửi: không được nhận lệnh trái phép. Thử lại bằng phiên mới đúng thông tin. Không lưu mã phiên trong EXE.
6. Thiết lập PIN riêng, thử đúng/sai, đổi PIN; kiểm tra chức năng hủy nhắc luôn có thể sử dụng, dừng/gỡ APK bằng Android bình thường. PIN không khóa hệ điều hành.
7. Mở thống kê, đồng ý và cấp Usage Access trong cài đặt Android; mở lại thống kê, kiểm tra số liệu khả dụng/không khả dụng, đặt giới hạn cục bộ và đọc lại, lưu lịch sử, sửa thời gian lưu và xóa. Thu hồi quyền/đồng ý, xác nhận không đọc hoặc xuất dữ liệu trái phép. Không dùng dữ liệu nhạy cảm để báo lỗi.
8. Kiểm tra CPU/RAM EXE bằng Task Manager khi chờ và gửi lệnh; APK qua công cụ pin Android, so sánh ít nhất một chu kỳ 24 giờ với mức sử dụng tương tự không có app. Ghi số đo thực, không mặc định đạt mục tiêu. Kiểm tra mất mạng và phục hồi, nhiều phiên nối tiếp.
9. Khi có build kế tiếp cùng application ID và khóa ký, kiểm tra cài đè giữ UUID, biệt danh, cấu hình, lịch sử. RC này chưa có bằng chứng cài đè bản chính thức trước đó.

Báo lại PASS/FAIL từng mục, model/Android, Windows version, lỗi quan sát và mức sử dụng tài nguyên. Không cần cung cấp mật khẩu hay nội dung thống kê riêng. Stable release vẫn yêu cầu các gate thực tế đạt.

## RC5 foreground LAN
Bật LAN, cấp quyền thông báo, ghép nối một lần, về Home/mở app khác và kiểm tra EXE gửi nhắc qua TLS. Đổi Wi-Fi rồi quay lại, xác minh tự nhận diện. Tắt thông báo dịch vụ và xác minh listener dừng; bật lại qua APK. Dừng qua nút thông báo, xác minh EXE offline, không tự khởi động lại. Thu hồi tại APK và kiểm tra khóa cũ bị từ chối. Sau force-stop hoặc reboot cần mở APK lại để kích hoạt. Không coi foreground service là đảm bảo hoạt động trong Doze. Đo mức pin thực tế khi dịch vụ bật.
