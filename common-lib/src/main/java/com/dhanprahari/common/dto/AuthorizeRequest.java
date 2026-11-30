package com.dhanprahari.common.dto;

import com.dhanprahari.common.Channel;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Request body of {@code POST /authorize}.
 *
 * <p>Money is always {@code long} paise. {@code txnId} must be unique per attempt: retrying the same
 * txnId is not de-duplicated yet (decided together with compensation in Phase 3).
 */
public record AuthorizeRequest(
        @NotBlank @Size(max = 64) @Pattern(regexp = "[A-Za-z0-9_-]+") String txnId,
        @NotBlank @Size(max = 64) String accountId,
        @Positive long amountPaise,
        @NotNull Channel channel,
        @NotBlank @Size(max = 64) String merchantId,
        @NotBlank @Pattern(regexp = "\\d{4}", message = "must be a 4-digit merchant category code") String merchantCategory) {
}
