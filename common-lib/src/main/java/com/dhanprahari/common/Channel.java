package com.dhanprahari.common;

/** Payment channel a transaction arrives on. Per-channel limits are keyed by these names. */
public enum Channel {
    UPI,
    WALLET,
    AEPS,
    BILL
}
