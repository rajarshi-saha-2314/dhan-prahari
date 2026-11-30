package com.dhanprahari.limits.counters;

/**
 * Aerospike rejected the write with KEY_BUSY: too many transactions queued on this one account record
 * (namespace {@code transaction-pending-limit}). The rejection happens before the write is applied, so,
 * unlike a timeout, it is never "in doubt": nothing was consumed and the caller can safely retry.
 */
public class CounterStoreBusyException extends CounterStoreUnavailableException {

    public CounterStoreBusyException(String message, Throwable cause) {
        super(message, cause);
    }
}
