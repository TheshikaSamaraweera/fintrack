package com.fintrack.notifications.internal;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/** Test stand-in for push services: records each message and answers with {@link #status}. */
public class RecordingPushTransport implements PushTransport {

    public record Sent(URI endpoint, Map<String, String> headers, byte[] body) {
    }

    public final List<Sent> sent = new CopyOnWriteArrayList<>();
    public volatile int status = 201;

    @Override
    public int send(URI endpoint, Map<String, String> headers, byte[] body) {
        sent.add(new Sent(endpoint, Map.copyOf(headers), body));
        return status;
    }
}
