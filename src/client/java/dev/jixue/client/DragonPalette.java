package dev.jixue.client;

import java.io.IOException;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

/** Physical-client preference. Never stored on an entity or sent to the server. */
enum DragonPalette {
    AUTO("palette.jixue.auto"), JADE("palette.jixue.jade"), VIOLET("palette.jixue.violet");

    final String title;

    DragonPalette(String title) {
        this.title = title;
    }

    String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    static DragonPalette parse(String value) {
        return valueOf(value.strip().toUpperCase(Locale.ROOT));
    }

    DragonPalette resolve(DragonPalette pack) {
        return this == AUTO ? (pack == VIOLET ? VIOLET : JADE) : this;
    }

    static DragonPalette load(Path file) throws IOException {
        if (Files.notExists(file))
            return AUTO;
        try {
            var json = JsonParser.parseString(Files.readString(file, UTF_8));
            if (json.isJsonObject() && json.getAsJsonObject().has("palette")) {
                var key = json.getAsJsonObject().get("palette");
                if (key.isJsonPrimitive() && key.getAsJsonPrimitive().isString())
                    return parse(key.getAsString());
            }
            throw new IllegalArgumentException("Missing palette in " + file);
        } catch (JsonParseException e) {
            throw new IllegalArgumentException("Malformed palette in " + file, e);
        }
    }

    void save(Path file) throws IOException {
        var json = new JsonObject();
        json.addProperty("palette", key());
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "jixue-dragon-", ".tmp");
        try {
            Files.writeString(temp, json + "\n", UTF_8);
            Files.move(temp, file, REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
