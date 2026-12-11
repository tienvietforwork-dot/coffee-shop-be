package com.coffeeshop.dto.request;

import jakarta.validation.constraints.NotNull;

public record ConsumingBatchRequest(@NotNull Long batchId) {
}
