package com.blackjack.server.net;

import com.blackjack.protocol.ErrorCode;
import com.blackjack.protocol.Message;
import com.blackjack.protocol.MessageType;
import com.blackjack.protocol.Payloads;
import com.blackjack.server.RequestException;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

/** Gson-based encoding of Message objects to/from JSON lines.*/
public class JsonCodec {
    private static final Gson GSON = new Gson();     // Gson is thread-safe; share one
    public String encode(Message m){

        return GSON.toJson(m);
    }
    public Message decode(String line)  {
        try{
            JsonObject obj = JsonParser.parseString(line).getAsJsonObject();
            String type = obj.get("type").getAsString();
            MessageType messageType = MessageType.valueOf(type);
            int requestId = (obj.has("requestId") && !obj.get("requestId").isJsonNull())? obj.get("requestId").getAsInt(): 0;
            JsonElement payloadElement = obj.get("payload");
            Object payload = (payloadElement != null && !payloadElement.isJsonNull())
                ? GSON.fromJson(payloadElement, messageType.payloadType())
                : new Payloads.Empty();
            return new Message(messageType, requestId, payload);
        }

        catch(JsonParseException | IllegalStateException | IllegalArgumentException
              | UnsupportedOperationException | NullPointerException e){
            throw new RequestException(ErrorCode.BAD_MESSAGE, "Invalid message: " + e.getMessage());
        }
    }
}
