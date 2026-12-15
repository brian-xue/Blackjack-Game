package com.blackjack.server;

import com.blackjack.protocol.ErrorCode;
import java.util.Objects;

/** Exception the server turns into an ERROR reply (section 8.1).*/
public class RequestException extends RuntimeException {
    private final ErrorCode code;

    public RequestException(ErrorCode code) {
        this(code, Objects.requireNonNull(code, "code must not be null").defaultText());
    }

    public RequestException(ErrorCode code, String message) {
        super(message);
        this.code = Objects.requireNonNull(code, "code must not be null");
    }

    public ErrorCode code() {
        return code;
    }
}
