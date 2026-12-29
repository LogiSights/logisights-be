package com.logisights.dispatch;

import jakarta.validation.constraints.NotNull;

public record UpdateDispatchRequest(@NotNull Boolean autoAssign) {
}
