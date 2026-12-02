package com.fintrack.notifications.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * VAPID keys for Web Push (RFC 8292), base64url: the public key is the 65-byte uncompressed P-256 point, the
 * private key the 32-byte scalar. Both blank = push disabled (in-app notifications still work).
 *
 * @param subject contact for push services: an https URL or mailto: address
 * @param async   send after the response on a virtual thread (tests turn this off to assert synchronously)
 */
@ConfigurationProperties("app.push")
record PushProperties(String vapidPublicKey, String vapidPrivateKey, String subject, Boolean async) {

    PushProperties {
        subject = subject == null || subject.isBlank() ? "mailto:admin@fintrack.invalid" : subject;
        async = async == null || async;
    }

    boolean enabled() {
        return vapidPublicKey != null && !vapidPublicKey.isBlank() && vapidPrivateKey != null
                && !vapidPrivateKey.isBlank();
    }
}
