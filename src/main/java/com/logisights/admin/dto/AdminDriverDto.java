package com.logisights.admin.dto;

import java.util.UUID;

public record AdminDriverDto(UUID id, String name, String phone, boolean available, long openParcels) {
}
