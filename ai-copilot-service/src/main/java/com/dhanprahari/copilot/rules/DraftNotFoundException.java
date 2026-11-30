package com.dhanprahari.copilot.rules;

/** → 404 */
public class DraftNotFoundException extends RuntimeException {

    public DraftNotFoundException(String draftId) {
        super("Draft '" + draftId + "' not found");
    }
}
