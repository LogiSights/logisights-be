package com.logisights.admin.dto;

import java.util.List;

public record AdminParcelPageDto(List<AdminParcelDto> items, long total, int page, int size) {
}
