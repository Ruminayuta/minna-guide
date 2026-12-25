package jp.kotk.guide;

import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.SignedJWT;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class WebPushTests {
    @Test void signsEmptyRequestForProviderOnly(@TempDir Path dir) throws Exception {
        var key=new ECKeyGenerator(Curve.P_256).generate();
        var file=Files.writeString(dir.resolve("test.jwk"),key.toJSONString());
        var push=new WebPush(file.toString(),"mailto:test@example.org");
        var request=push.request("https://fcm.googleapis.com/fcm/send/example");
        assertEquals(0,request.bodyPublisher().orElseThrow().contentLength());
        String auth=request.headers().firstValue("Authorization").orElseThrow();
        var jwt=SignedJWT.parse(auth.substring(8,auth.indexOf(',')));
        assertTrue(jwt.verify(new ECDSAVerifier(key.toPublicJWK())));
        assertEquals("https://fcm.googleapis.com",jwt.getJWTClaimsSet().getAudience().getFirst());
        assertTrue(auth.endsWith("k="+push.publicKey()));
    }

    @Test void onlyAcceptSupportedServices() {
        assertTrue(WebPush.allowed("https://web.push.apple.com/abc"));
        assertFalse(WebPush.allowed("https://example.org/push"));
        assertFalse(WebPush.allowed("http://fcm.googleapis.com/path"));
        assertFalse(WebPush.allowed("https://fcm.googleapis.com:8443/path"));
        assertFalse(WebPush.allowed(null));
    }
}
