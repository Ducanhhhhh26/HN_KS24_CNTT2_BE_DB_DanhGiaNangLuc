# Bài làm CinemaBox – Database + Backend

Họ tên: Nguyen Duc Anh
Mã sinh viên: PTIT_HN_105
Lớp: CNTT2

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [x] I1  - [x] I2  - [x] I3  - [x] Endpoint GET /api/bookings/{id}
- [x] F1  - [x] F2  - [x] F3  - [x] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có): Đã kiểm thử bằng `Phase1VerificationTest` và `TuKiemTraTest`.

## Pha 2 (được dùng AI)

### Cách bạn chống bán vượt số ghế khi nhiều người đặt cùng lúc

- Sử dụng **Pessimistic Write Lock (`LockModeType.PESSIMISTIC_WRITE` / `SELECT ... FOR UPDATE`)** thông qua `ShowtimeRepository.findByIdForUpdate(showtimeId)` bên trong `@Transactional` của `BookingService.create(...)`. Nhờ đó, các giao dịch đặt vé vào **cùng một suất chiếu** được tuần tự hoá trên bản ghi suất chiếu đó (không bị race condition đọc cùng số ghế cũ, không bán vượt ghế và không từ chối nhầm khi còn ghế), còn các giao dịch vào **suất chiếu khác nhau** vẫn chạy song song.
- Bổ sung ràng buộc trực tiếp trong cơ sở dữ liệu `CONSTRAINT ck_showtimes_available_seats CHECK (available_seats >= 0)` ở `src/main/resources/schema.sql` để tầng CSDL tự chặn mọi thao tác làm `available_seats` âm.
- Đã kiểm chứng bằng các test đa luồng `datVeDongThoiMotSuat_khongBanVuotVaKhongTuChoiNham`, `datVeDongThoiHaiSuat_khongSuatNaoBanVuot`, `datVeDongThoiLanThanhToanLoi_duLieuVaMaTraVeDung` và kiểm tra trực tiếp `UPDATE showtimes SET available_seats = -1` trong `BookingApiTest`.

### Cách bạn hoàn tác khi thanh toán lỗi

- Trong `BookingService.create(...)` (đánh dấu `@Transactional`), logic kiểm tra đủ ghế và tính `totalAmount` xong mới gọi `paymentGateway.charge(customerId, totalAmount)`, và **chỉ trừ `availableSeats` + lưu `Booking` (`CONFIRMED`) sau khi thanh toán thành công**.
- Khi cổng thanh toán ném `PaymentFailedException` (một `RuntimeException`), Spring tự động rollback transaction nên `showtimes.available_seats` giữ nguyên và không phát sinh bản ghi `bookings` nào; đồng thời `GlobalExceptionHandler` bắt `PaymentFailedException` và trả về HTTP `402` với mã lỗi `PAYMENT_FAILED` đúng định dạng `ApiError`.

### Test bạn đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)

- **`Phase1VerificationTest`**:
  - `sqlInternQueriesReturnExpectedColumnsAndOrder`: Kiểm tra kết quả, tên cột và thứ tự sắp xếp của `i1_phim_dai.sql`, `i2_suat_theo_gia.sql`, `i3_ve_da_huy.sql`.
  - `sqlFresherQueriesAndPromotionsConstraintsWork`: Kiểm tra `f2_doanh_thu_theo_phong.sql`, `f3_phim_ban_chay.sql`, và các ràng buộc bảng `promotions` trong `f1_promotions.sql` (trùng `code`, `movie_id` không tồn tại, `discount_percent` ngoài `1..50`, `valid_to < valid_from`, quá 20 ký tự, `NULL` cột bắt buộc).
  - `bookingDetailEndpointWorksAndHandlesNotFound`: Kiểm tra `GET /api/bookings/{id}` trả đúng 7 trường và định dạng `startTime`, trả `404 NOT_FOUND` khi không tồn tại.
  - `customerApiWorksAcrossCreateGetListAndErrorCases`: Kiểm tra tạo khách hàng (`201`, mặc định `STANDARD`), đọc chi tiết (`200`/`404`), trùng email (`409 CONFLICT`), validation (`400 VALIDATION_FAILED` với `details`), JSON hỏng / `page` âm / `size` ngoài `1..20` (`400 BAD_REQUEST`), và phân trang sắp xếp `createdAt` giảm dần.
- **`BookingApiTest`**:
  - `datVeHopLe_tinhDungTienVaGiamGiaGold`: Kiểm tra `POST /api/bookings` cho khách `STANDARD` và `GOLD` (giảm 15% làm tròn xuống), đặt đúng bằng số ghế còn lại.
  - `datVeSaiDuLieu_khongTonTai_khongDuGhe`: Kiểm tra `quantity` ngoài `1..8` (`400 VALIDATION_FAILED`), không tồn tại khách/suất (`404 NOT_FOUND`), hết ghế (`409 NOT_ENOUGH_SEATS`).
  - `thanhToanBiTuChoi_duLieuDuocHoanTac`: Kiểm tra thanh toán > 1.000.000đ trả `402 PAYMENT_FAILED`, `available_seats` giữ nguyên và không tạo vé `CONFIRMED`.
  - `datVeDongThoiMotSuat_khongBanVuotVaKhongTuChoiNham`: 25 luồng đặt đồng thời vào suất có 20 ghế -> đúng 20 vé `201`, 5 lỗi `409`, `available_seats = 0`, mọi vé `CONFIRMED` đều có `payment_ref`.
  - `datVeDongThoiLanThanhToanLoi_duLieuVaMaTraVeDung`: 16 luồng đặt đồng thời gồm 8 luồng hợp lệ (3 vé, 750.000đ) và 8 luồng vượt hạn mức thanh toán (5 vé, 1.250.000đ) -> đúng 8 mã `201`, 8 mã `402`, số ghế còn lại khớp chính xác.
  - `datVeDongThoiHaiSuat_khongSuatNaoBanVuot`: 24 luồng đặt đồng thời vào 2 suất chiếu khác nhau -> không suất nào bán vượt, số ghế khớp số vé.
  - `huyVeVaRangBuocCoSoDuLieu`: Kiểm tra `POST /api/bookings/{id}/cancel` (`200 CANCELLED` và hoàn ghế, `409 INVALID_STATE` khi huỷ lại, `404 NOT_FOUND` khi không tồn tại) và kiểm tra CSDL tự chặn `available_seats < 0`.

### Nhật ký dùng AI

| # | Bạn hỏi AI điều gì | AI gợi ý gì | Bạn giữ / sửa / bỏ, vì sao |
|---|---|---|---|
| 1 | Thiết kế cơ chế chống bán vượt ghế khi nhiều luồng đặt vé đồng thời trên H2 | Dùng `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`) trên `Showtime` kết hợp `@Transactional` | **Giữ** vì phù hợp với `LOCK_TIMEOUT=10000` đã cấu hình sẵn, không khoá chéo giữa các suất khác nhau và tránh từ chối nhầm `409` khi luồng khác bị lỗi thanh toán. Đã kiểm chứng bằng các test đồng thời trong `BookingApiTest`. |
| 2 | Cách hoàn tác khi `PaymentGateway.charge` ném `PaymentFailedException` | Dùng `@Transactional` mặc định rollback mọi `RuntimeException`, chỉ trừ ghế và lưu `Booking` sau khi `charge` thành công | **Giữ** và bổ sung thêm `GlobalExceptionHandler` ánh xạ `PaymentFailedException` -> `402 PAYMENT_FAILED`. Đã kiểm chứng bằng `thanhToanBiTuChoi_duLieuDuocHoanTac` và `datVeDongThoiLanThanhToanLoi_duLieuVaMaTraVeDung`. |
| 3 | Viết test tự động JUnit 5 cho đặt vé đồng thời, huỷ vé và ràng buộc CSDL | Dùng `ExecutorService` + `CountDownLatch` đồng bộ thời điểm gửi request song song qua `MockMvc` | **Giữ và chỉnh sửa** để dùng `@DirtiesContext(AFTER_EACH_TEST_METHOD)` giúp dữ liệu mỗi test độc lập hoàn toàn với `TuKiemTraTest`. Đã chạy toàn bộ 13 test xanh với Gradle. |
