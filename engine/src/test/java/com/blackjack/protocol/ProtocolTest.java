package com.blackjack.protocol;

import static org.junit.jupiter.api.Assertions.*;

import com.blackjack.engine.rules.Action;
import org.junit.jupiter.api.Test;

/** Tests for Message, MessageType and ErrorCode. */
public class ProtocolTest {

    @Test
    public void ofUsesRequestIdZero() {
        Message m = Message.of(MessageType.PONG, new Payloads.Empty());
        assertEquals(MessageType.PONG, m.type());
        assertEquals(0, m.requestId());
    }

    @Test
    public void replyCopiesRequestId() {
        Message request = new Message(MessageType.PLACE_BET, 7, new Payloads.Bet(20));
        Message reply = Message.reply(request, MessageType.BALANCE, new Payloads.Balance(980));
        assertEquals(7, reply.requestId());
        assertEquals(MessageType.BALANCE, reply.type());
        assertEquals(980, reply.payloadAs(Payloads.Balance.class).chips());
    }

    @Test
    public void errorBuildsErrorPayload() {
        Message request = new Message(MessageType.ACTION, 3, new Payloads.ActionRequest(Action.HIT));
        Message err = Message.error(request, ErrorCode.NOT_YOUR_TURN, "wait");
        assertEquals(MessageType.ERROR, err.type());
        assertEquals(3, err.requestId());
        Payloads.Error payload = err.payloadAs(Payloads.Error.class);
        assertEquals(ErrorCode.NOT_YOUR_TURN, payload.code());
        assertEquals("wait", payload.message());
    }

    @Test
    public void payloadAsWithWrongTypeThrows() {
        Message m = Message.of(MessageType.BALANCE, new Payloads.Balance(1));
        assertThrows(ClassCastException.class, () -> m.payloadAs(Payloads.Bet.class));
    }

    @Test
    public void everyMessageTypeHasAPayloadType() {
        for (MessageType t : MessageType.values()) {
            assertNotNull(t.payloadType(), t.name());
        }
        assertEquals(TableSnapshot.class, MessageType.TABLE_STATE.payloadType());
        assertEquals(Payloads.Credentials.class, MessageType.LOGIN.payloadType());
        assertEquals(Payloads.JoinRoom.class, MessageType.JOIN_ROOM.payloadType());
    }

    @Test
    public void everyErrorCodeHasText() {
        for (ErrorCode code : ErrorCode.values()) {
            String text = code.defaultText();
            assertNotNull(text);
            assertNotEquals("Unknown error.", text, code.name());
        }
    }
}
