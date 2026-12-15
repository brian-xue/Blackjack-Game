package com.blackjack.protocol;

/** Envelope for one newline-delimited JSON message.*/
public record Message(MessageType type, int requestId, Object payload) {
    public static Message of(MessageType type, Object payload) {
        return new Message(type, 0, payload);
    }          // requestId 0
    public static Message reply(Message request, MessageType type, Object payload) {
        return new Message(type, request.requestId(), payload);
    }  // copies requestId
    public static Message error(Message request, ErrorCode code, String text) {
        return new Message(MessageType.ERROR, request.requestId(), new Payloads.Error(code, text));
    }
    public <T> T payloadAs(Class<T> cls) {
        return cls.cast(payload);
    }
}
