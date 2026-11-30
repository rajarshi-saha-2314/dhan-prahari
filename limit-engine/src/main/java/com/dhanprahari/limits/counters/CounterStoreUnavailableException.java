package com.dhanprahari.limits.counters;

/** The counter store could not answer in time. /authorize fails closed with HTTP 503 and counts nothing. */
public class CounterStoreUnavailableException extends RuntimeException {

    public CounterStoreUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
