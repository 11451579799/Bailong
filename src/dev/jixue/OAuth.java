package dev.jixue;

import com.google.gson.*;
import com.sun.net.httpserver.*;
import java.io.*;
import java.math.BigInteger;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.*;
import java.security.spec.RSAPublicKeySpec;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Local public client: OpenAI dynamic registration, PKCE, OIDC, direct plan usage.
 * Credentials only live in memory. Registration numbers and opaque device ID survive restarts.
 */
final class OAuth {
    static final String ISSUER = "https://auth.openai.com", API = "https://api.openai.com/v1";
    static final String DYNAMIC = "dynamic_agent_client", CALLBACK = "/auth/callback";
    static final String PERMISSION = "chatgpt.tokens.use.direct";
    static final URI USAGE = URI.create("https://chatgpt.com/settings/usage");
    private static final String TOKEN = ISSUER + "/api/accounts/oauth/token",
            REVOKE = ISSUER + "/api/accounts/oauth/revoke";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private static final Gson JSON = new Gson();

    static final class Book {
        final Path file;
        final Properties p = new Properties();

        Book(Path folder) throws Exception {
            Files.createDirectories(folder);
            file = folder.resolve("accounts.properties");
            if (Files.exists(file))
                try (var in = Files.newInputStream(file)) {
                    p.load(in);
                }
            if (!p.containsKey("host")) {
                p.setProperty("host", "urn:uuid:" + UUID.randomUUID());
                save();
            }
            require(p.getProperty("host").matches("urn:uuid:[a-f0-9-]{36}"));
        }

        synchronized void save() throws Exception {
            Path tmp = Files.createTempFile(file.getParent(), "registration-", ".tmp");
            try {
                if (tmp.getFileSystem().supportedFileAttributeViews().contains("posix"))
                    Files.setPosixFilePermissions(tmp, PosixFilePermissions.fromString("rw-------"));
                try (var o = Files.newOutputStream(tmp)) {
                    p.store(o, "Jixue public registration IDs. No tokens.");
                }
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tmp);
            }
        }

        String host() {
            return p.getProperty("host");
        }

        int count() {
            return Integer.parseInt(p.getProperty("count", "0"));
        }

        String client(int n) {
            return n == 0 ? DYNAMIC : p.getProperty("id." + n);
        }

        synchronized int retain(int n, String id) throws Exception {
            require(id != null && id.matches("[A-Za-z0-9_-]{3,256}") && !id.equals(DYNAMIC));
            if (n == 0) {
                for (int i = 1; i <= count(); i++)
                    if (id.equals(client(i)))
                        return i;
                n = count() + 1;
                p.setProperty("id." + n, id);
                p.setProperty("count", "" + n);
                save();
            } else
                require(id.equals(client(n)));
            return n;
        }

        synchronized boolean bind(int n, String subject) throws Exception {
            String key = "user." + n;
            String identity = hash(client(n) + "\n" + subject);
            require(identity.equals(p.getProperty(key, identity)));
            boolean first = !p.containsKey(key);
            p.setProperty(key, identity);
            p.setProperty("last", "" + n);
            save();
            return first;
        }
    }

    static void require(boolean ok) throws PlanFailure {
        if (!ok)
            throw new PlanFailure("验证未通过 · 请重新登录");
    }

    static String b64(byte[] in) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(in);
    }

    static byte[] decode(String s) {
        return Base64.getUrlDecoder().decode(s);
    }

    static String hash(String text) throws Exception {
        return b64(MessageDigest.getInstance("SHA-256").digest(text.getBytes(UTF_8)));
    }

    static String random() {
        byte[] b = new byte[32];
        RANDOM.nextBytes(b);
        return b64(b);
    }

    static String encode(Map<String, String> p) {
        StringJoiner fields = new StringJoiner("&");
        p.forEach((k, v) -> fields.add(URLEncoder.encode(k, UTF_8) + "=" + URLEncoder.encode(v, UTF_8)));
        return fields.toString();
    }

    static Map<String, String> query(String raw) throws Exception {
        require(raw != null && raw.length() <= 8192);
        Map<String, String> fields = new HashMap<>();
        for (String s : raw.split("&")) {
            String[] pair = s.split("=", 2);
            require(pair.length == 2);
            require(fields.put(URLDecoder.decode(pair[0], UTF_8), URLDecoder.decode(pair[1], UTF_8)) == null);
        }
        return fields;
    }

    static final class Attempt {
        final String state = random(), nonce = random(), verifier = random(), client, host;
        final CompletableFuture<Map<String, String>> result = new CompletableFuture<>();
        final HttpServer server;
        final String redirect;

        Attempt(String client, String host) throws Exception {
            this.client = client;
            this.host = host;
            server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 4);
            redirect = "http://127.0.0.1:" + server.getAddress().getPort() + CALLBACK;
            server.createContext(CALLBACK, this::callback);
            server.setExecutor(Executors.newThreadPerTaskExecutor(Thread.ofVirtual().factory()));
            server.start();
        }

        URI browser() throws Exception {
            Map<String, String> f = new LinkedHashMap<>();
            f.put("client_id", client);
            if (client.equals(DYNAMIC))
                f.put("agent_name_hint", "Jixue Dragon");
            f.put("ext_agent_host_id", host);
            f.put("response_type", "code");
            f.put("redirect_uri", redirect);
            f.put("scope", "openid profile email offline_access resource.invoke " + PERMISSION);
            f.put("resource", API);
            f.put("state", state);
            f.put("nonce", nonce);
            f.put("code_challenge_method", "S256");
            f.put("code_challenge", hash(verifier));
            return URI.create(ISSUER + "/api/accounts/authorize?" + encode(f));
        }

        void callback(HttpExchange x) throws IOException {
            Map<String, String> q = null;
            try {
                require(x.getRequestMethod().equals("GET") && x.getRequestURI().getRawPath().equals(CALLBACK));
                require(("127.0.0.1:" + server.getAddress().getPort()).equals(x.getRequestHeaders().getFirst("Host")));
                Map<String, String> input = query(x.getRequestURI().getRawQuery());
                require(!result.isDone() && state.equals(input.get("state")));
                q = input;
            } catch (Exception ignored) {
            }
            String msg = q == null ? "Invalid or expired sign-in request."
                    : q.containsKey("error") ? "Authorization cancelled. You can close this page."
                            : "Return to Minecraft to finish connecting. You can close this page.";
            byte[] body = msg.getBytes(UTF_8);
            try (x) {
                x.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
                x.getResponseHeaders().set("Cache-Control", "no-store");
                x.getResponseHeaders().set("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'");
                x.getResponseHeaders().set("Referrer-Policy", "no-referrer");
                x.sendResponseHeaders(q == null ? 400 : 200, body.length);
                x.getResponseBody().write(body);
            } finally {
                if (q != null)
                    result.complete(q);
            }
        }

        String issued(Map<String, String> m) throws Exception {
            require(state.equals(m.get("state")));
            if (m.containsKey("error"))
                throw new PlanFailure("未获授权 · 继续使用本地战术");
            String id = m.getOrDefault("client_id", client);
            require(client.equals(DYNAMIC) || id.equals(client));
            require(!id.equals(DYNAMIC) && !m.getOrDefault("code", "").isBlank());
            return id;
        }

        void close() {
            result.cancel(false);
            server.stop(0);
        }
    }

    static String value(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    static JsonObject object(byte[] b) {
        return JsonParser.parseString(new String(b, UTF_8)).getAsJsonObject();
    }

    static String verify(String jwt, String client, String nonce, JsonArray keys, long now) throws Exception {
        String[] raw = jwt.split("\\.", -1);
        require(raw.length == 3 && jwt.length() < 65536);
        JsonObject h = object(decode(raw[0]));
        String kid = value(h, "kid");
        require("RS256".equals(value(h, "alg")) && !kid.isBlank() && !h.has("crit"));
        boolean ok = false;
        for (JsonElement v : keys) {
            JsonObject k = v.getAsJsonObject();
            if (!kid.equals(value(k, "kid")) || !"RSA".equals(value(k, "kty")) ||
                    k.has("use") && !"sig".equals(value(k, "use")) || k.has("alg") && !"RS256".equals(value(k, "alg")))
                continue;
            var modulus = new BigInteger(1, decode(value(k, "n")));
            require(modulus.bitLength() >= 2048);
            var pub = KeyFactory.getInstance("RSA")
                    .generatePublic(new RSAPublicKeySpec(modulus, new BigInteger(1, decode(value(k, "e")))));
            var verifier = Signature.getInstance("SHA256withRSA");
            verifier.initVerify(pub);
            verifier.update((raw[0] + "." + raw[1]).getBytes(StandardCharsets.US_ASCII));
            if (verifier.verify(decode(raw[2]))) {
                ok = true;
                break;
            }
        }
        require(ok);
        JsonObject claims = object(decode(raw[1]));
        require(ISSUER.equals(value(claims, "iss")) && !value(claims, "sub").isBlank()
                && nonce.equals(value(claims, "nonce")));
        var aud = claims.get("aud");
        if (aud.isJsonArray()) {
            require(aud.getAsJsonArray().contains(new JsonPrimitive(client)));
            if (aud.getAsJsonArray().size() > 1)
                require(client.equals(value(claims, "azp")));
        } else
            require(client.equals(aud.getAsString()));
        if (claims.has("azp"))
            require(client.equals(value(claims, "azp")));
        require(claims.get("exp").getAsLong() > now - 15 && claims.get("iat").getAsLong() <= now + 30);
        if (claims.has("nbf"))
            require(claims.get("nbf").getAsLong() <= now + 30);
        return value(claims, "sub");
    }

    static HttpRequest.Builder request(String url) {
        return HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(12)).header("Accept",
                "application/json");
    }

    static HttpRequest form(String url, Map<String, String> fields) {
        return request(url).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(encode(fields))).build();
    }

    static byte[] send(HttpRequest req) throws Exception {
        HttpResponse<byte[]> r = HTTP.send(req, HttpResponse.BodyHandlers.ofByteArray());
        int code = r.statusCode();
        if (code == 429)
            throw new PlanFailure("已达用量或频率限制 · 管理用量");
        if (code == 401 || code == 403)
            throw new PlanFailure("授权失效或无权限 · 请重新登录");
        if (code != 200)
            throw new PlanFailure("服务返回 " + code + " · 保持本地战术");
        if (r.body().length > 1_048_576)
            throw new PlanFailure("应答超出限制");
        return r.body();
    }

    record Model(String slug, String name) {
    }

    static List<Model> catalog(JsonObject obj) throws Exception {
        List<Model> models = new ArrayList<>();
        for (var e : obj.getAsJsonArray("models")) {
            JsonObject m = e.getAsJsonObject();
            String slug = value(m, "slug");
            if ("list".equals(value(m, "visibility")) && slug.matches("[A-Za-z0-9._-]{1,120}")) {
                String title = value(m, "display_name");
                models.add(new Model(slug, title.isEmpty() ? slug : title));
            }
        }
        if (models.isEmpty())
            throw new PlanFailure("此账户暂无可用模型");
        return List.copyOf(models);
    }

    static final class Connection {
        private String access, refresh;
        private long expiry;
        final String id;
        final int index;
        boolean first;
        List<Model> models = List.of();

        Connection(String id, int n, JsonObject tokens) throws Exception {
            this.id = id;
            index = n;
            update(tokens, true);
        }

        private void update(JsonObject tokens, boolean initial) throws Exception {
            String scope = value(tokens, "scope");
            if ((initial || tokens.has("scope")) && !Arrays.asList(scope.split("\\s+")).contains(PERMISSION))
                throw new PlanFailure("未授权使用 ChatGPT 方案");
            String a = value(tokens, "access_token"), r = value(tokens, "refresh_token");
            require("bearer".equalsIgnoreCase(value(tokens, "token_type")) && !a.isBlank());
            long life = tokens.get("expires_in").getAsLong();
            require(life > 0);
            access = a;
            if (!r.isEmpty())
                refresh = r;
            expiry = Instant.now().getEpochSecond() + life;
        }

        synchronized String bearer() throws Exception {
            if (access == null)
                throw new PlanFailure("请先登录");
            if (expiry <= Instant.now().getEpochSecond() + 90) {
                if (refresh == null)
                    throw new PlanFailure("授权已过期 · 请重新登录");
                var fields = Map.of("grant_type", "refresh_token", "client_id", id, "refresh_token", refresh,
                        "resource", API);
                update(object(send(form(TOKEN, fields))), false);
            }
            return "Bearer " + access;
        }

        synchronized boolean end() {
            String r = refresh;
            access = null;
            refresh = null;
            expiry = 0;
            if (r == null)
                return false;
            for (int i = 0; i < 2; i++) {
                try {
                    if (i > 0)
                        Thread.sleep(900);
                    send(form(REVOKE, Map.of("client_id", id, "token", r, "token_type_hint", "refresh_token")));
                    return true;
                } catch (Exception ignored) {
                }
            }
            return false;
        }

        void loadModels() throws Exception {
            models = catalog(object(send(request(API + "/models").header("Authorization", bearer()).build())));
        }

        Battle.Move ask(Model model, Battle.State state) throws Exception {
            HttpRequest r = request(API + "/responses").setHeader("Accept", "text/event-stream")
                    .header("Authorization", bearer()).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload(model, state))).build();
            return stream(send(r));
        }
    }

    static String payload(Model model, Battle.State state) {
        return JSON.toJson(Map.of("model", model.slug, "input",
                List.of(Map.of("role", "user", "content", state.instruction())), "stream", true, "store", false));
    }

    /** Decode only a complete SSE turn. An incomplete, ambiguous or malformed result cannot steer the boss. */
    static Battle.Move stream(byte[] bytes) throws Exception {
        StringBuilder word = new StringBuilder();
        boolean done = false;
        for (String line : new String(bytes, UTF_8).split("\\R")) {
            if (!line.startsWith("data:"))
                continue;
            String data = line.substring(5).strip();
            if (data.isEmpty() || data.equals("[DONE]"))
                continue;
            var event = JsonParser.parseString(data).getAsJsonObject();
            switch (value(event, "type")) {
            case "response.output_text.delta" -> word.append(value(event, "delta"));
            case "response.completed" -> done = true;
            case "error", "response.failed", "response.incomplete" -> throw new PlanFailure("模型应答未完成 · 本地接管");
            }
            if (word.length() > 24)
                return null;
        }
        return done ? Battle.Move.only(word.toString()) : null;
    }

    static Connection login(Book book, int selected, Attempt a) throws Exception {
        Map<String, String> m;
        try {
            m = a.result.get(180, TimeUnit.SECONDS);
        } finally {
            a.close();
        }
        String id = a.issued(m);
        int n = book.retain(selected, id);
        JsonObject t = object(send(form(TOKEN, Map.of("grant_type", "authorization_code", "client_id", id,
                "code", m.get("code"), "code_verifier", a.verifier, "redirect_uri", a.redirect, "resource", API))));
        var jwks = object(send(request(ISSUER + "/.well-known/jwks.json").build()));
        String sub = verify(value(t, "id_token"), id, a.nonce, jwks.getAsJsonArray("keys"),
                Instant.now().getEpochSecond());
        Connection c = new Connection(id, n, t);
        c.first = book.bind(n, sub);
        c.loadModels();
        return c;
    }

    private OAuth() {
    }
}
