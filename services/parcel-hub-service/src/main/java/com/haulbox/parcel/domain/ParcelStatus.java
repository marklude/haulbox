package com.haulbox.parcel.domain;

public enum ParcelStatus {
    RECEIVED,
    SORTING,
    CROSS_DOCK_ASSIGNED,
    LOADED_ON_TRAILER,
    DISPATCHED,
    DELIVERED,
    HOLD_NO_CAPACITY,
    CANCELLED
}
