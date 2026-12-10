package com.coffeeshop.dto.response;

/** materialCount: số nguyên liệu đang dùng đơn vị này (đang dùng thì không xóa được) */
public record UnitResponse(Long id, String name, long materialCount) {
}
