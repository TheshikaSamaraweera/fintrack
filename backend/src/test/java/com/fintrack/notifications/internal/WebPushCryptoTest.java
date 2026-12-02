package com.fintrack.notifications.internal;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.Signature;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** RFC 8291 (message encryption) and RFC 8292 (VAPID), implemented with JDK crypto only. */
class WebPushCryptoTest {

    private static final Base64.Decoder B64 = Base64.getUrlDecoder();
    private static final Base64.Encoder ENC = Base64.getUrlEncoder().withoutPadding();

    /** RFC 8291 Appendix A. */
    @Test
    void matchesTheRfc8291TestVector() throws Exception {
        KeyPair sender = WebPushCrypto.keyPair(
                B64.decode("BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8"),
                B64.decode("yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw"));
        byte[] body = WebPushCrypto.encrypt(
                "When I grow up, I want to be a watermelon".getBytes(StandardCharsets.UTF_8),
                B64.decode("BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4"),
                B64.decode("BTBZMqHH6r4Tts7J_aSIgg"),
                sender, B64.decode("DGv6ra1nlYgDCS1FRnbzlw"));
        assertThat(ENC.encodeToString(body)).isEqualTo(
                "DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A_yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN");
    }

    @Test
    void randomEncryptionsDiffer() throws Exception {
        KeyPair ua = WebPushCrypto.generateKeyPair();
        byte[] uaPublic = WebPushCrypto.publicKeyBytes(ua);
        byte[] auth = new byte[16];
        byte[] a = WebPushCrypto.encrypt("hi".getBytes(StandardCharsets.UTF_8), uaPublic, auth);
        byte[] b = WebPushCrypto.encrypt("hi".getBytes(StandardCharsets.UTF_8), uaPublic, auth);
        assertThat(a).isNotEqualTo(b);
        // salt(16) + rs(4) + idlen(1) + key(65) + ciphertext(2 + delimiter 1 + tag 16)
        assertThat(a).hasSize(16 + 4 + 1 + 65 + 3 + 16);
    }

    @Test
    void vapidJwtIsSignedWithEs256AndVerifiesWithThePublicKey() throws Exception {
        KeyPair vapid = WebPushCrypto.generateKeyPair();
        String jwt = WebPushCrypto.vapidJwt(vapid, "https://fcm.googleapis.com", "https://fintrack.example",
                1_800_000_000L);
        String[] parts = jwt.split("\\.");
        assertThat(new String(B64.decode(parts[0]), StandardCharsets.UTF_8))
                .isEqualTo("{\"typ\":\"JWT\",\"alg\":\"ES256\"}");
        assertThat(new String(B64.decode(parts[1]), StandardCharsets.UTF_8)).isEqualTo(
                "{\"aud\":\"https://fcm.googleapis.com\",\"exp\":1800000000,\"sub\":\"https://fintrack.example\"}");
        byte[] signature = B64.decode(parts[2]);
        assertThat(signature).hasSize(64);
        Signature verify = Signature.getInstance("SHA256withECDSAinP1363Format");
        verify.initVerify(vapid.getPublic());
        verify.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
        assertThat(verify.verify(signature)).isTrue();
    }

    @Test
    void rejectsAKeyThatIsNotAnUncompressedP256Point() {
        assertThatThrownBy(() -> WebPushCrypto.publicKey(new byte[33])).isInstanceOf(IllegalArgumentException.class);
    }
}
