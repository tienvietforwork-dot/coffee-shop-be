package com.coffeeshop.integration;

/**
 * Kết quả đưa một tin SMS / Zalo cho nhà cung cấp. {@code accepted} chỉ là đã nhận yêu cầu, chưa phải khách đã nhận tin.
 * {@code unknown}: mất kết nối giữa chừng, không biết đã nhận hay chưa — lần sau phải gửi lại với cùng mã yêu cầu để không gửi trùng.
 */
public record SendResult(boolean accepted, boolean unknown, String providerRef, String error) {
    public static SendResult ok(String ref) {
        return new SendResult(true, false, ref, null);
    }

    public static SendResult rejected(String error) {
        return new SendResult(false, false, null, error);
    }

    public static SendResult noAnswer(String error) {
        return new SendResult(false, true, null, error);
    }
}
