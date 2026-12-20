package dev.jixue;

import dev.jixue.Battle.Move;
import com.google.gson.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.security.*;
import java.security.interfaces.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static dev.jixue.OAuth.*;

public final class SelfTest {
    private static int passed;

    static void check(boolean ok) {
        if (!ok)
            throw new AssertionError("case " + (passed + 1));
        passed++;
    }

    interface Block {
        void call() throws Exception;
    }

    static void reject(Block b) throws Exception {
        try {
            b.call();
        } catch (Exception expected) {
            passed++;
            return;
        }
        throw new AssertionError("should have rejected #" + (passed + 1));
    }

    static String enc(String s) {
        return b64(s.getBytes(UTF_8));
    }

    static String jwt(PrivateKey privateKey, String body) throws Exception {
        String full = enc("{\"kid\":\"unit\",\"alg\":\"RS256\"}") + "." + enc(body);
        var sign = Signature.getInstance("SHA256withRSA");
        sign.initSign(privateKey);
        sign.update(full.getBytes(UTF_8));
        return full + "." + b64(sign.sign());
    }

    private static void testDragonPalette() throws Exception {
        Path file = Files.createTempFile(Path.of("build"), "dragon-palette-", ".properties");
        try {
            check(DragonPalette.load(file) == DragonPalette.AUTO);
            check(DragonPalette.AUTO.resolve(DragonPalette.AUTO) == DragonPalette.JADE);
            check(DragonPalette.AUTO.resolve(DragonPalette.VIOLET) == DragonPalette.VIOLET);
            check(DragonPalette.AUTO.resolve(DragonPalette.JADE) == DragonPalette.JADE);
            check(DragonPalette.JADE.resolve(DragonPalette.VIOLET) == DragonPalette.JADE);
            check(DragonPalette.VIOLET.resolve(DragonPalette.JADE) == DragonPalette.VIOLET);
            Files.writeString(file, "palette = Violet\nother=kept\n");
            check(DragonPalette.load(file) == DragonPalette.VIOLET);
            for (var p : DragonPalette.values()) {
                p.save(file);
                check(DragonPalette.load(file) == p && Files.readString(file).contains("other=kept"));
            }
            Files.writeString(file, "palette=missing\n");
            reject(() -> DragonPalette.load(file));
        } finally {
            Files.deleteIfExists(file);
        }
    }

    public static void main(String[] args) throws Exception {
        testDragonPalette();
        MotionStorageTest.run();
        FlightTest.run();
        var book = new Book(Files.createTempDirectory(Path.of("build"), "test-"));
        var a = new Attempt(DYNAMIC, book.host());
        try {
            var fields = query(a.browser().getRawQuery());
            check(a.browser().getHost().equals("auth.openai.com"));
            check(fields.get("client_id").equals(DYNAMIC) && fields.get("agent_name_hint").equals("Jixue Dragon"));
            check(fields.get("code_challenge").equals(hash(a.verifier)));
            check(fields.get("scope").contains(PERMISSION) && fields.get("redirect_uri").equals(a.redirect));
            check(a.redirect.startsWith("http://127.0.0.1:"));
            reject(() -> query("state=abc&state=twice"));
            var client = HttpClient.newHttpClient();
            check(client.send(HttpRequest.newBuilder(URI.create(a.redirect + "?state=nope")).build(),
                    HttpResponse.BodyHandlers.discarding()).statusCode() == 400 && !a.result.isDone());
            var endpoint = URI.create(a.redirect + "?state=" + a.state + "&client_id=oaiapp_unit&code=test");
            check(client.send(HttpRequest.newBuilder(endpoint).build(), HttpResponse.BodyHandlers.discarding())
                    .statusCode() == 200);
            check(a.issued(a.result.get()).equals("oaiapp_unit"));
            check(client.send(HttpRequest.newBuilder(endpoint).build(), HttpResponse.BodyHandlers.discarding())
                    .statusCode() == 400);
            reject(() -> a.issued(Map.of("state", a.state, "code", "invalid")));
            reject(() -> a.issued(Map.of("state", a.state, "error", "access_denied")));
        } finally {
            a.close();
        }
        var n = book.retain(0, "oaiapp_unit");
        check(book.bind(n, "test1"));
        reject(() -> book.bind(n, "other-subject"));
        var same = new Book(book.file.getParent());
        check(same.client(n).equals("oaiapp_unit") && same.host().equals(book.host()));
        var b = new Attempt(same.client(n), same.host());
        try {
            check(!query(b.browser().getRawQuery()).containsKey("agent_name_hint"));
            reject(() -> b.issued(Map.of("state", b.state, "code", "xyz", "client_id", "different")));
            check(b.issued(Map.of("state", b.state, "code", "xyz")).equals(same.client(n)));
        } finally {
            b.close();
        }
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        var pair = gen.generateKeyPair();
        var pub = (RSAPublicKey) pair.getPublic();
        var keys = new JsonArray();
        var key = new JsonObject();
        key.addProperty("kid", "unit");
        key.addProperty("kty", "RSA");
        key.addProperty("alg", "RS256");
        key.addProperty("n", b64(pub.getModulus().toByteArray()));
        key.addProperty("e", b64(pub.getPublicExponent().toByteArray()));
        keys.add(key);
        String data = "{\"nonce\":\"unique\",\"iss\":\"https://auth.openai.com\",\"sub\":\"abc\",\"aud\":\"oaiapp_unit\",\"exp\":2000,\"iat\":995}";
        var token = jwt(pair.getPrivate(), data);
        check(verify(token, "oaiapp_unit", "unique", keys, 1000).equals("abc"));
        reject(() -> verify(token, "oaiapp_unit", "other", keys, 1000));
        reject(() -> verify(token, "different", "unique", keys, 1000));
        reject(() -> verify(token, "oaiapp_unit", "unique", keys, 3000));
        reject(() -> verify(jwt(pair.getPrivate(), data.replace("auth.openai.com", "example.org")), "oaiapp_unit",
                "unique", keys, 1000));
        reject(() -> verify(jwt(gen.generateKeyPair().getPrivate(), data), "oaiapp_unit", "unique", keys, 1000));
        var t = JsonParser.parseString(
                "{\"scope\":\"openid\",\"access_token\":\"test\",\"token_type\":\"bearer\",\"expires_in\":3600}")
                .getAsJsonObject();
        reject(() -> new Connection("oaiapp_unit", n, t));
        t.addProperty("scope", PERMISSION + " openid");
        check(new Connection("oaiapp_unit", n, t).bearer().equals("Bearer test"));
        check(!Files.readString(book.file).contains("token_type") && !Files.readString(book.file).contains("test1"));
        var options = catalog(JsonParser.parseString(
                "{\"models\":[{\"slug\":\"test-gpt\",\"visibility\":\"list\"},{\"slug\":\"private\",\"visibility\":\"hide\"}]}")
                .getAsJsonObject());
        check(options.size() == 1 && options.get(0).slug().equals("test-gpt"));
        check(Battle.tail(10, 10, -.17));
        check(!Battle.tail(2, 2, -.17) && !Battle.tail(10, 10, .89));
        check(!Battle.tail(10, -10, 0) && !Battle.tail(16, 16, 0));
        check(new Battle.State(1, 100, 100, 12, 1, false, 0, 0, null, false).local(0) == Battle.Move.TAIL);
        var s = new Battle.State(2, 64, 85, 10, 1, true, 2, 11, Battle.Move.DASH, false);
        var request = JsonParser.parseString(payload(options.getFirst(), s)).getAsJsonObject();
        check(request.size() == 4 && !request.get("store").getAsBoolean() && request.get("stream").getAsBoolean()
                && request.get("input").isJsonArray());
        String partial = "event: response.output_text.delta\ndata: {\"type\":\"response.output_text.delta\",\"delta\":\"HA\"}\n\ndata: {\"type\":\"response.output_text.delta\",\"delta\":\"IL\"}\n\n";
        String ok = partial + "data: {\"type\":\"response.completed\"}\n\n";
        check(stream(ok.getBytes(UTF_8)) == Battle.Move.HAIL && s.suitable(Battle.Move.HAIL));
        check(stream(partial.getBytes(UTF_8)) == null);
        check(stream(ok.replace("HA", "CMD:").getBytes(UTF_8)) == null);
        reject(() -> stream(ok.replace("completed", "failed").getBytes(UTF_8)));
        check(Battle.phase(.8F) == 1 && Battle.phase(.5F) == 2 && Battle.phase(.3F) == 3);
        check(Battle.cone(11, .99) && !Battle.cone(11, .1) && !Battle.cone(18, 1));
        check(!Battle.ring(2) && Battle.ring(6) && !Battle.ring(13));
        check(!s.suitable(Battle.Move.DASH) && s.local(1) != null);
        chains();
        countersAndFaults();
        TerrainTest.run();
        System.out.println("PASS " + passed
                + " checks: loopback PKCE, registration, OIDC, scope, SSE, tactics, chains, arena geometry.");
    }

    private static Battle.State duel(int phase, int range, Move last) {
        return new Battle.State(phase, 100, 100, range, 1, false, 0, 0, last, false);
    }

    private static void countersAndFaults() {
        check(Battle.inBiteLane(10, 0, 5, 2.75) && !Battle.inBiteLane(10, 0, 5, -2.76));
        check(Battle.inBiteLane(-6, 8, -3, 4) && !Battle.inBiteLane(-6, 8, 3, -4));
        check(!Battle.inBiteLane(0, 10, 0, 10.1) && !Battle.inBiteLane(0, 0, 0, 0));
        check(!Battle.exposed(Move.LANCE, 9.99) && Battle.exposed(Move.LANCE, 10));
        check(Battle.exposed(Move.LANCE, 18) && !Battle.exposed(Move.LANCE, 19));
        check(!Battle.breaksReturn(Move.DASH, 12, true, 7) && !Battle.breaksReturn(Move.LANCE, 11, false, 7));
        check(!Battle.breaksReturn(Move.LANCE, 12, true, 2.99F) && Battle.breaksReturn(Move.LANCE, 12, true, 3));
        check(Move.ECLIPSE.pulse(Battle.AFTERSHOCK) && Battle.AFTERSHOCK < Move.ECLIPSE.duration()
                && !Move.ECLIPSE.pulse(Battle.AFTERSHOCK - 1) && Battle.AFTERSHOCK - Battle.FAULT_WARNING >= 20);
        check(!Battle.faultHit(0, 2.49, 0) && Battle.faultHit(0, 2.5, 0) && Battle.faultHit(0, 14, 0));
        check(!Battle.faultHit(0, 14.01, 0) && !Battle.faultHit(1.16, 8, 0) && Battle.faultHit(1.15, 8, 0));
        check(!Battle.faultHit(0, 8, .65) && Battle.faultHit(0, 8, -1.17) && !Battle.faultHit(0, 8, -2.5));
        for (int i = 0; i < 6; i++) {
            double gap = Battle.ray(i, true);
            check(!Battle.faultHit(Math.sin(gap) * 5, Math.cos(gap) * 5, 0));
            for (int r = 3; r <= 9; r++)
                check(Battle.faultHit(DragonTerrain.fractureX(i, r), DragonTerrain.fractureZ(i, r), -.17));
        }
        for (boolean landed : new boolean[] { true, false }) {
            var c = new Battle.Chain();
            c.next(duel(3, 7, null), 0, Move.PETAL, false, false, false, false, false);
            c.next(duel(3, 7, Move.PETAL), 1, null, false, false, false, false, false);
            check(c.next(duel(3, 7, Move.ECLIPSE), 2, Move.LANCE, false, false, false, false, false) == Move.LANCE);
            check(c.gap(landed) == (landed ? 8 : 12));
            var state = new Battle.State(3, 25, 90, 7, 1, false, 0, 0, Move.LANCE, landed);
            check(c.next(state, 3, null, false, false, false, false, false) == (landed ? Move.WAVE : Move.TAIL));
            check(!c.pending() && c.gap(true) == c.gap(false));
        }
    }

    private static void chains() {
        check(Battle.phase(.66F) == 2 && Battle.phase(Math.nextUp(.66F)) == 1);
        check(Battle.phase(.33F) == 3 && Battle.phase(Math.nextUp(.33F)) == 2);
        var c = new Battle.Chain();
        Move last = null;
        for (int i = 0; i < 4; i++) {
            last = c.next(duel(1, 9, last), i, Move.STAR, false, false, false, false, false);
            check(!c.assisted() && last.tier() == 1 && c.pending() == (i == 3));
        }
        check(last == Move.HAIL && c.rest() == 0 && c.gap(false) == 20);
        check(c.next(duel(1, 9, last), 4, Move.FROST, false, false, false, false, false) == Move.DASH);
        check(!c.pending() && c.rest() == 50 && c.gap(false) == 0);
        check(c.next(duel(2, 9, null), 5, null, true, false, false, false, false) == Move.THUNDER);
        check(c.pending() && c.gap(false) == 16 && c.rest() == 0);
        check(c.next(duel(2, 9, Move.THUNDER), 6, null, false, false, false, false, false) == Move.LANCE);
        check(!c.pending() && c.rest() == 44 && c.gap(false) == 0);
        check(c.next(duel(2, 9, Move.LANCE), 7, Move.DASH, false, false, false, false, false) == Move.DASH);
        check(c.assisted() && c.pending() && c.rest() == 0);
        check(c.next(duel(2, 9, Move.DASH), 8, null, false, false, false, false, false) == Move.TAIL);
        check(!c.assisted() && !c.pending() && c.rest() == 44);
        check(c.next(duel(3, 9, null), 9, null, true, false, false, false, false) == Move.STAR);
        check(c.next(duel(3, 9, Move.STAR), 10, null, false, false, false, false, false) == Move.LANCE);
        check(c.pending() && c.rest() == 0 && c.gap(false) == 12);
        check(c.next(duel(3, 9, Move.LANCE), 11, null, false, false, false, false, false) == Move.ECLIPSE);
        check(!c.pending() && c.rest() == 38 && c.gap(false) == 0);
        check(c.next(duel(3, 9, null), 12, Move.PETAL, false, true, false, false, false) == Move.DASH);
        check(!c.assisted() && c.pending());
        check(c.next(duel(3, 9, Move.DASH), 13, null, false, false, false, true, false) == Move.TAIL);
        check(!c.pending() && c.rest() == 38);
        check(c.next(duel(2, 9, null), 14, null, false, false, true, false, false) == Move.DASH);
        c.reset();
        check(!c.pending() && c.rest() == 0 && c.gap(false) == 0 && !c.assisted());
        check(c.next(duel(2, 32, null), 15, null, false, false, false, false, true) == Move.DASH);
        check(c.next(duel(2, 2, Move.DASH), 16, null, false, true, false, false, false) == Move.WAVE);
        check(!c.pending() && c.rest() == 0 && c.gap(false) == 16);
    }
}
