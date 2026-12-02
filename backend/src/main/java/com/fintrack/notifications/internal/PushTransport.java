package com.fintrack.notifications.internal;

import java.net.URI;
import java.util.Map;

/** Sends one encrypted push message. A seam so tests don't call real push services. */
interface PushTransport {

    /** @return the push service's HTTP status */
    int send(URI endpoint, Map<String, String> headers, byte[] body) throws Exception;
}
