package jp.kotk.guide;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jwt.*;
import java.net.URI;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

// 本文のない通知。質問や会員情報は配信サービスに渡さない。
@Component
class WebPush {
    private final ECKey key;
    private final String contact;
    private final HttpClient client = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();

    WebPush(@Value("${GUIDE_PUSH_KEY_FILE:}") String file,
            @Value("${GUIDE_PUSH_CONTACT:}") String contact) throws Exception {
        this.contact=contact;
        key=file.isBlank()?null:ECKey.parse(Files.readString(Path.of(file)));
        if (key!=null && (!key.isPrivate() || !Curve.P_256.equals(key.getCurve())
                || !contact.matches("mailto:[^\\s@]+@[^\\s@]+")))
            throw new IllegalArgumentException("通知鍵と連絡先を確認してください");
    }

    String publicKey() {
        if(key==null)return "";
        byte[] bytes=ByteBuffer.allocate(65).put((byte)4).put(key.getX().decode()).put(key.getY().decode()).array();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static boolean allowed(String address) {
        if(address==null || address.length()>1800)return false;
        try {
            URI uri=URI.create(address);
            String host=uri.getHost();
            if(!"https".equals(uri.getScheme()) || host==null || uri.getPort()!=-1 ||
                uri.getRawUserInfo()!=null || uri.getFragment()!=null || uri.getPath().length()<2)return false;
            return Set.of("fcm.googleapis.com","updates.push.services.mozilla.com",
                "web.push.apple.com").contains(host) || host.endsWith(".notify.windows.com");
        } catch(IllegalArgumentException invalid) { return false; }
    }

    HttpRequest request(String endpoint) throws JOSEException {
        Library.require(allowed(endpoint));
        URI to=URI.create(endpoint);
        var claims=new JWTClaimsSet.Builder().audience("https://"+to.getHost()).subject(contact)
            .expirationTime(Date.from(Instant.now().plusSeconds(3600))).build();
        var header=new JWSHeader.Builder(JWSAlgorithm.ES256).type(JOSEObjectType.JWT).build();
        var token=new SignedJWT(header,claims);
        token.sign(new ECDSASigner(key));
        return HttpRequest.newBuilder(to).timeout(Duration.ofSeconds(10))
            .header("Authorization","vapid t="+token.serialize()+", k="+publicKey())
            .header("TTL","300").POST(HttpRequest.BodyPublishers.noBody()).build();
    }

    int send(String endpoint) throws Exception {
        return client.send(request(endpoint),HttpResponse.BodyHandlers.discarding()).statusCode();
    }
}
