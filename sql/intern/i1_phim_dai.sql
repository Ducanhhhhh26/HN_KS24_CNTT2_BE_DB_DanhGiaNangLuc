-- I1. Phim chính kịch, hài dài từ 100 phút (xem đề). Viết MỘT câu SELECT bên dưới, kết thúc bằng dấu ;
SELECT m.title, m.genre, m.duration_min
FROM movies m
WHERE m.genre IN ('DRAMA', 'COMEDY')
  AND m.duration_min >= 100
ORDER BY m.duration_min DESC, m.title ASC;
