package vn.rikkei.cinemabox.common;

/** Ném ra khi dữ liệu xung đột với trạng thái/ràng buộc duy nhất (409 CONFLICT). */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
