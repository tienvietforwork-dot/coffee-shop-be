package com.coffeeshop.crm.dto.response;

import java.time.LocalDateTime;

public record BulkInteractionAssignmentResponse(
        int assignedCustomers,
        Long staffId,
        String channel,
        LocalDateTime remindAt
) { }
