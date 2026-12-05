package com.haulbox.parcel.domain;

public enum ParcelStatus {
    RECEIVED,
    SORTING,
    CROSS_DOCK_ASSIGNED,
    LOADED_ON_TRAILER,
    DISPATCHED,
    HOLD_NO_CAPACITY,
    CANCELLED
}
