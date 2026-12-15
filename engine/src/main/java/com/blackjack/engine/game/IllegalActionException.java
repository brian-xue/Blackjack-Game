package com.blackjack.engine.game;

import com.blackjack.protocol.ErrorCode;

/** Thrown when an action is not legal in the current state. See implementation.md. */
public class IllegalActionException extends RuntimeException {

    private ErrorCode code;
    public IllegalActionException(ErrorCode code, String message)
    {
        super(message);
        this.code = code;
    }
    public ErrorCode code() {
        return code;
    }
}
