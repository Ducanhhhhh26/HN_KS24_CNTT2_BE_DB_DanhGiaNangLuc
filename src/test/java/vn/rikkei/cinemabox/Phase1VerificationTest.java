package vn.rikkei.cinemabox;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class Phase1VerificationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String readSql(String relativePath) throws Exception {
        return Files.readString(Path.of("sql", relativePath), StandardCharsets.UTF_8);
    }

    @Test
    void sqlInternQueriesReturnExpectedColumnsAndOrder() throws Exception {
        List<Map<String, Object>> i1 = jdbcTemplate.queryForList(readSql("intern/i1_phim_dai.sql"));
        assertEquals(List.of("Lời Hứa Năm Ấy", "Ba Chàng Ngốc Ở Đà Lạt", "Nụ Cười Mùa Thu"),
                i1.stream().map(r -> (String) r.get("title")).toList());
        assertTrue(i1.get(0).containsKey("genre") && i1.get(0).containsKey("duration_min"));

        List<Map<String, Object>> i2 = jdbcTemplate.queryForList(readSql("intern/i2_suat_theo_gia.sql"));
        assertEquals(3, i2.size());
        assertEquals(110000L, ((Number) i2.get(0).get("price")).longValue());
        assertEquals(100000L, ((Number) i2.get(1).get("price")).longValue());
        assertEquals(90000L, ((Number) i2.get(2).get("price")).longValue());
        assertTrue(i2.get(0).containsKey("title")
                && i2.get(0).containsKey("room_name")
                && i2.get(0).containsKey("start_time"));

        List<Map<String, Object>> i3 = jdbcTemplate.queryForList(readSql("intern/i3_ve_da_huy.sql"));
        assertEquals(2, i3.size());
        assertEquals(8L, ((Number) i3.get(0).get("booking_id")).longValue());
        assertEquals(3L, ((Number) i3.get(1).get("booking_id")).longValue());
        assertTrue(i3.get(0).containsKey("full_name")
                && i3.get(0).containsKey("email")
                && i3.get(0).containsKey("title")
                && i3.get(0).containsKey("created_at"));
    }

    @Test
    void sqlFresherQueriesAndPromotionsConstraintsWork() throws Exception {
        // F2: Doanh thu theo phòng (mọi phòng, chỉ CONFIRMED, đếm suất không trùng)
        List<Map<String, Object>> f2 = jdbcTemplate.queryForList(readSql("fresher/f2_doanh_thu_theo_phong.sql"));
        assertEquals(4, f2.size());
        assertEquals("Phòng IMAX", f2.get(0).get("room_name"));
        assertEquals(4L, ((Number) f2.get(0).get("so_suat")).longValue());
        assertEquals(1254000L, ((Number) f2.get(0).get("doanh_thu")).longValue());

        // F3: Phim bán chạy (>= 2 lượt CONFIRMED)
        List<Map<String, Object>> f3 = jdbcTemplate.queryForList(readSql("fresher/f3_phim_ban_chay.sql"));
        assertEquals(List.of("Hành Tinh Cát Đỏ", "Biệt Đội Sấm Sét", "Nụ Cười Mùa Thu"),
                f3.stream().map(r -> (String) r.get("title")).toList());
        assertEquals(8L, ((Number) f3.get(0).get("tong_ve")).longValue());
        assertEquals(2L, ((Number) f3.get(0).get("so_luot_dat")).longValue());

        // F1: CREATE TABLE promotions & test ràng buộc
        jdbcTemplate.execute("DROP TABLE IF EXISTS promotions");
        jdbcTemplate.execute(readSql("fresher/f1_promotions.sql"));
        try {
            // Hợp lệ: movie_id NULL, valid_to == valid_from, created_at tự điền
            jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) VALUES (?, ?, ?, ?, ?)",
                    "SALE10", 10, null, "2026-12-01", "2026-12-01");
            Map<String, Object> row = jdbcTemplate.queryForMap("SELECT * FROM promotions WHERE code = 'SALE10'");
            assertNotNull(row.get("id"));
            assertNotNull(row.get("created_at"));

            // Hợp lệ: movie_id tồn tại
            jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) VALUES (?, ?, ?, ?, ?)",
                    "MOVIE50", 50, 1L, "2026-12-01", "2026-12-10");

            // Sai: trùng code
            assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) VALUES (?, ?, ?, ?, ?)",
                    "SALE10", 20, null, "2026-12-01", "2026-12-05"));

            // Sai: movie_id không tồn tại
            assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) VALUES (?, ?, ?, ?, ?)",
                    "BADMV", 15, 9999L, "2026-12-01", "2026-12-05"));

            // Sai: discount_percent ngoài [1, 50]
            assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) VALUES (?, ?, ?, ?, ?)",
                    "DISC0", 0, null, "2026-12-01", "2026-12-05"));
            assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) VALUES (?, ?, ?, ?, ?)",
                    "DISC51", 51, null, "2026-12-01", "2026-12-05"));

            // Sai: valid_to < valid_from
            assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) VALUES (?, ?, ?, ?, ?)",
                    "BADDATE", 10, null, "2026-12-10", "2026-12-01"));

            // Sai: code quá 20 ký tự
            assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) VALUES (?, ?, ?, ?, ?)",
                    "123456789012345678901", 10, null, "2026-12-01", "2026-12-05"));

            // Sai: NULL ở cột bắt buộc
            assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) VALUES (?, ?, ?, ?, ?)",
                    null, 10, null, "2026-12-01", "2026-12-05"));
        } finally {
            jdbcTemplate.execute("DROP TABLE IF EXISTS promotions");
        }
    }

    @Test
    void bookingDetailEndpointWorksAndHandlesNotFound() throws Exception {
        mvc.perform(get("/api/bookings/3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(3))
                .andExpect(jsonPath("$.customerName").value("Nguyễn Văn An"))
                .andExpect(jsonPath("$.movieTitle").value("Hành Tinh Cát Đỏ"))
                .andExpect(jsonPath("$.startTime").value("2026-12-04T20:30:00"))
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.totalAmount").value(180000))
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        mvc.perform(get("/api/bookings/9999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void customerApiWorksAcrossCreateGetListAndErrorCases() throws Exception {
        // Tạo mới hợp lệ (mặc định STANDARD)
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Trần Thị Thu",
                                  "email": "thu.tran@example.com",
                                  "phone": "0912345678"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(9))
                .andExpect(jsonPath("$.fullName").value("Trần Thị Thu"))
                .andExpect(jsonPath("$.email").value("thu.tran@example.com"))
                .andExpect(jsonPath("$.phone").value("0912345678"))
                .andExpect(jsonPath("$.memberLevel").value("STANDARD"))
                .andExpect(jsonPath("$.createdAt").exists());

        // Đọc lại khách hàng vừa tạo
        mvc.perform(get("/api/customers/9"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("thu.tran@example.com"));

        // Khách không tồn tại -> 404
        mvc.perform(get("/api/customers/9999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        // Trùng email -> 409 CONFLICT
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Người Khác",
                                  "email": "thu.tran@example.com"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("CONFLICT"));

        // Sai validation -> 400 VALIDATION_FAILED với details đúng field
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "   ",
                                  "email": "khong-phai-email",
                                  "phone": "12345",
                                  "memberLevel": "VIP"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details[*].field", hasItem("fullName")))
                .andExpect(jsonPath("$.details[*].field", hasItem("email")))
                .andExpect(jsonPath("$.details[*].field", hasItem("phone")))
                .andExpect(jsonPath("$.details[*].field", hasItem("memberLevel")));

        // JSON hỏng -> 400 BAD_REQUEST
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{broken-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));

        // Danh sách phân trang mặc định (createdAt giảm dần -> khách mới id=9 đứng đầu)
        mvc.perform(get("/api/customers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(5))
                .andExpect(jsonPath("$.totalElements").value(9))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content", hasSize(5)))
                .andExpect(jsonPath("$.content[0].id").value(9));

        // Trang vượt quá -> 200 với content rỗng, totalElements đúng
        mvc.perform(get("/api/customers?page=5&size=5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.totalElements").value(9));

        // page âm, size ngoài 1..20, hoặc không phải số -> 400 BAD_REQUEST
        mvc.perform(get("/api/customers?page=-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));
        mvc.perform(get("/api/customers?size=0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));
        mvc.perform(get("/api/customers?size=21"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));
        mvc.perform(get("/api/customers?page=abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));
    }
}
