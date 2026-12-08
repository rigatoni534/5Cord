package com.fivecord.net;

import java.io.IOException;

public class ApiException extends IOException {
    /** HTTP status, or 0 for a network failure (no connection, timeout, TLS...). */
    public final int status;
    /** Discord JSON error code if present. */
    public final int code;
    /** Raw response body for HTTP errors (field errors, captcha requests), or null. */
    public String body;

    public ApiException(int status, int code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public ApiException(IOException cause) {
        super(cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage(), cause);
        this.status = 0;
        this.code = 0;
    }

    public boolean isNetwork() { return status == 0; }
    public boolean isUnauthorized() { return status == 401; }

    public String userMessage() {
        if (status == 0) return "No connection to Discord. Check your network.";
        if (status == 401) return "Your token is invalid or expired.";
        if (status == 403) return "You don't have permission to do that.";
        if (status == 404) return "Not found.";
        if (status == 429) return "Rate limited by Discord, try again shortly.";
        String m = getMessage();
        return m != null && m.length() > 0 ? m : ("Error " + status);
    }
}
