package com.coffeeshop.crm.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;

@Schema(description = "Giao một lịch chăm sóc chung cho nhiều khách hàng")
public record BulkInteractionAssignmentRequest(
        @NotEmpty(message = "Chọn ít nhất một khách hàng")
        @Size(max = 500, message = "Mỗi lần chỉ được phân công tối đa 500 khách hàng")
        List<@NotNull @Positive Long> customerIds,
        @NotNull(message = "Chọn nhân viên phụ trách") @Positive Long staffId,
        @NotBlank @Pattern(regexp = "CALL|CHAT|EMAIL|IN_STORE|NOTE") String channel,
        @NotBlank(message = "Nhập nội dung kế hoạch chăm sóc") @Size(max = 10000) String content,
        @Size(max = 10000) String note,
        LocalDateTime remindAt
) { }
