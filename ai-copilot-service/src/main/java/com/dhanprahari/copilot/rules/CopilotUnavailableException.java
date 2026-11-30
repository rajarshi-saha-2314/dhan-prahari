package com.dhanprahari.copilot.rules;

/** The LLM provider failed (network, 401, 429 after retries...). → 503; nothing was drafted. */
public class CopilotUnavailableException extends RuntimeException {

    public CopilotUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
