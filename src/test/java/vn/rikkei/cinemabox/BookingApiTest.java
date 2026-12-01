package vn.rikkei.cinemabox;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class BookingApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void datVeHopLe_tinhDungTienVaGiamGiaGold() throws Exception {
        // Khách STANDARD (id=2), suất 9 (price=80000, available=100), quantity=2 -> 160000
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "customerId": 2, "showtimeId": 9, "quantity": 2 }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerId").value(2))
                .andExpect(jsonPath("$.showtimeId").value(9))
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.totalAmount").value(160000))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.paymentRef", startsWith("PAY-")))
                .andExpect(jsonPath("$.createdAt").exists());

        Integer seats9 = jdbcTemplate.queryForObject(
                "SELECT available_seats FROM showtimes WHERE id = 9", Integer.class);
        assertEquals(98, seats9);

        // Khách GOLD (id=1), suất 7 (price=90000, available=8), quantity=3 -> 270000 * 85% = 229500
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "customerId": 1, "showtimeId": 7, "quantity": 3 }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalAmount").value(229500))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        Integer seats7 = jdbcTemplate.queryForObject(
                "SELECT available_seats FROM showtimes WHERE id = 7", Integer.class);
        assertEquals(5, seats7);

        // Đặt đúng bằng số ghế còn lại (5 ghế) -> thành công, còn 0 ghế
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "customerId": 2, "showtimeId": 7, "quantity": 5 }
                                """))
                .andExpect(status().isCreated());

        Integer seats7After = jdbcTemplate.queryForObject(
                "SELECT available_seats FROM showtimes WHERE id = 7", Integer.class);
        assertEquals(0, seats7After);
    }

    @Test
    void datVeSaiDuLieu_khongTonTai_khongDuGhe() throws Exception {
        // quantity ngoài [1..8] -> 400 VALIDATION_FAILED
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "customerId": 2, "showtimeId": 9, "quantity": 9 }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details[*].field", hasItem("quantity")));

        // Khách hàng không tồn tại -> 404
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "customerId": 9999, "showtimeId": 9, "quantity": 1 }
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        // Suất chiếu hết ghế (id=10 có 0 ghế) -> 409 NOT_ENOUGH_SEATS
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "customerId": 2, "showtimeId": 10, "quantity": 1 }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("NOT_ENOUGH_SEATS"));

        Integer seats10 = jdbcTemplate.queryForObject(
                "SELECT available_seats FROM showtimes WHERE id = 10", Integer.class);
        assertEquals(0, seats10);
    }

    @Test
    void thanhToanBiTuChoi_duLieuDuocHoanTac() throws Exception {
        // Suất 14 có price=250000, available=40; đặt 5 vé -> 1.250.000 > 1.000.000 -> 402 PAYMENT_FAILED
        Long beforeCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM bookings WHERE showtime_id = 14 AND status = 'CONFIRMED'", Long.class);

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "customerId": 2, "showtimeId": 14, "quantity": 5 }
                                """))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.status").value(402))
                .andExpect(jsonPath("$.error").value("PAYMENT_FAILED"));

        Integer seatsAfter = jdbcTemplate.queryForObject(
                "SELECT available_seats FROM showtimes WHERE id = 14", Integer.class);
        Long afterCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM bookings WHERE showtime_id = 14 AND status = 'CONFIRMED'", Long.class);

        assertEquals(40, seatsAfter);
        assertEquals(beforeCount, afterCount);
    }

    @Test
    void datVeDongThoiMotSuat_khongBanVuotVaKhongTuChoiNham() throws Exception {
        // Suất 6 ban đầu có 20 ghế, price=110000. Gửi đồng thời 25 request đặt 1 vé.
        int totalThreads = 25;
        List<Integer> statuses = runConcurrentBookings(totalThreads, idx ->
                """
                { "customerId": 2, "showtimeId": 6, "quantity": 1 }
                """);

        long createdCount = statuses.stream().filter(s -> s == 201).count();
        long notEnoughCount = statuses.stream().filter(s -> s == 409).count();

        assertEquals(20L, createdCount);
        assertEquals(5L, notEnoughCount);
        assertEquals(totalThreads, createdCount + notEnoughCount);

        Integer seatsAfter = jdbcTemplate.queryForObject(
                "SELECT available_seats FROM showtimes WHERE id = 6", Integer.class);
        assertEquals(0, seatsAfter);

        Long missingPayRef = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM bookings WHERE showtime_id = 6 AND status = 'CONFIRMED' AND payment_ref IS NULL",
                Long.class);
        assertEquals(0L, missingPayRef);
    }

    @Test
    void datVeDongThoiLanThanhToanLoi_duLieuVaMaTraVeDung() throws Exception {
        // Suất 14 có 40 ghế, price=250000.
        // 8 luồng đặt 3 vé (750k -> 201) + 8 luồng đặt 5 vé (1.250k -> 402).
        int totalThreads = 16;
        List<Integer> statuses = runConcurrentBookings(totalThreads, idx -> (idx % 2 == 0)
                ? """
                  { "customerId": 2, "showtimeId": 14, "quantity": 3 }
                  """
                : """
                  { "customerId": 2, "showtimeId": 14, "quantity": 5 }
                  """);

        long createdCount = statuses.stream().filter(s -> s == 201).count();
        long paymentFailedCount = statuses.stream().filter(s -> s == 402).count();

        assertEquals(8L, createdCount);
        assertEquals(8L, paymentFailedCount);

        Integer seatsAfter = jdbcTemplate.queryForObject(
                "SELECT available_seats FROM showtimes WHERE id = 14", Integer.class);
        assertEquals(16, seatsAfter);

        Long confirmedSeats = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM bookings WHERE showtime_id = 14 AND status = 'CONFIRMED'",
                Long.class);
        assertEquals(24L, confirmedSeats);
    }

    @Test
    void datVeDongThoiHaiSuat_khongSuatNaoBanVuot() throws Exception {
        // Suất 7 (8 ghế, price=90000) và Suất 13 (19 ghế, price=85000)
        int totalThreads = 24;
        List<Integer> statuses = runConcurrentBookings(totalThreads, idx -> (idx % 2 == 0)
                ? """
                  { "customerId": 2, "showtimeId": 7, "quantity": 2 }
                  """
                : """
                  { "customerId": 2, "showtimeId": 13, "quantity": 3 }
                  """);

        // Suất 7 có 8 ghế, 12 luồng đặt 2 vé -> đúng 4 thành công (8 vé), 8 lỗi 409
        // Suất 13 có 19 ghế, 12 luồng đặt 3 vé -> đúng 6 thành công (18 vé, còn 1 ghế), 6 lỗi 409
        long createdCount = statuses.stream().filter(s -> s == 201).count();
        long conflictCount = statuses.stream().filter(s -> s == 409).count();
        assertEquals(10L, createdCount);
        assertEquals(14L, conflictCount);

        Integer seats7 = jdbcTemplate.queryForObject(
                "SELECT available_seats FROM showtimes WHERE id = 7", Integer.class);
        Integer seats13 = jdbcTemplate.queryForObject(
                "SELECT available_seats FROM showtimes WHERE id = 13", Integer.class);
        assertEquals(0, seats7);
        assertEquals(1, seats13);
    }

    @Test
    void huyVeVaRangBuocCoSoDuLieu() throws Exception {
        // Tạo vé mới ở suất 9 (ban đầu 100 ghế)
        MvcResult res = mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "customerId": 2, "showtimeId": 9, "quantity": 4 }
                                """))
                .andExpect(status().isCreated())
                .andReturn();

        Long newId = jdbcTemplate.queryForObject("SELECT MAX(id) FROM bookings", Long.class);
        assertEquals(96, jdbcTemplate.queryForObject(
                "SELECT available_seats FROM showtimes WHERE id = 9", Integer.class));

        // Huỷ vé -> 200, status=CANCELLED, hoàn 4 ghế
        mvc.perform(post("/api/bookings/" + newId + "/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(newId))
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        assertEquals(100, jdbcTemplate.queryForObject(
                "SELECT available_seats FROM showtimes WHERE id = 9", Integer.class));

        // Huỷ lại lần nữa -> 409 INVALID_STATE
        mvc.perform(post("/api/bookings/" + newId + "/cancel"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVALID_STATE"));

        // Huỷ vé không tồn tại -> 404 NOT_FOUND
        mvc.perform(post("/api/bookings/9999/cancel"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        // CSDL tự chặn available_seats âm
        assertThrows(DataAccessException.class, () ->
                jdbcTemplate.update("UPDATE showtimes SET available_seats = -1 WHERE id = 9"));
    }

    @FunctionalInterface
    private interface PayloadSupplier {
        String get(int index);
    }

    private List<Integer> runConcurrentBookings(int threadCount, PayloadSupplier payloadSupplier) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);
        List<Callable<Integer>> tasks = new ArrayList<>();

        for (int i = 0; i < threadCount; i++) {
            final String body = payloadSupplier.get(i);
            tasks.add(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                MvcResult result = mvc.perform(post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                        .andReturn();
                return result.getResponse().getStatus();
            });
        }

        List<Future<Integer>> futures = new ArrayList<>();
        for (Callable<Integer> task : tasks) {
            futures.add(pool.submit(task));
        }

        ready.await(5, TimeUnit.SECONDS);
        start.countDown();

        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> f : futures) {
            statuses.add(f.get(15, TimeUnit.SECONDS));
        }
        pool.shutdown();
        pool.awaitTermination(5, TimeUnit.SECONDS);
        return statuses;
    }
}
