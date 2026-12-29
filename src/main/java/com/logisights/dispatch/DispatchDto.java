package com.logisights.dispatch;

public record DispatchDto(boolean autoAssign, int maxOpenParcels, long waitingParcels) {
}
