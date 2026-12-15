package com.blackjack.protocol;

/** Error codes shared by client and server (section 5.1). See implement-instruction.md. */
public enum ErrorCode {
    NOT_LOGGED_IN, BAD_CREDENTIALS, USERNAME_TAKEN, INVALID_USERNAME, INVALID_PASSWORD,
    ALREADY_LOGGED_IN, ROOM_NOT_FOUND, ROOM_FULL, ROOM_PRIVATE, ROOM_IN_PROGRESS, ALREADY_IN_ROOM,
    NOT_HOST, NOT_YOUR_TURN, WRONG_PHASE, ACTION_NOT_ALLOWED, INVALID_BET, INSUFFICIENT_CHIPS,
    BAD_MESSAGE, SERVER_ERROR;

    public String defaultText(){
        switch (this) {
            case NOT_LOGGED_IN: return "You are not logged in.";
            case BAD_CREDENTIALS: return "Invalid username or password.";
            case USERNAME_TAKEN: return "Username is already taken.";
            case INVALID_USERNAME: return "Username must be 3-16 characters: letters, numbers or underscore.";
            case INVALID_PASSWORD: return "Password must be at least 6 characters.";
            case ALREADY_LOGGED_IN: return "You are already logged in.";
            case ROOM_NOT_FOUND: return "Room not found.";
            case ROOM_FULL: return "Room is full.";
            case ROOM_PRIVATE: return "Room is private.";
            case ROOM_IN_PROGRESS: return "Room is in progress.";
            case ALREADY_IN_ROOM: return "You are already in a room.";
            case NOT_HOST: return "You are not the host of this room.";
            case NOT_YOUR_TURN: return "It is not your turn to act.";
            case WRONG_PHASE: return "Action not allowed in this phase of the round.";
            case ACTION_NOT_ALLOWED: return "Action not allowed for this hand or seat.";
            case INVALID_BET: return "Bet amount is invalid. Must be between 10 and 500, and even.";
            case INSUFFICIENT_CHIPS: return "You do not have enough chips to place that bet.";
            case BAD_MESSAGE: return "Message could not be parsed or was invalid.";
            case SERVER_ERROR: return "An internal server error occurred. Please try again later.";
        }
        return "Unknown error.";
    }
}
