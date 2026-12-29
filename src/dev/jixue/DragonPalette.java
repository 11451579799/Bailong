package dev.jixue;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;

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

    private static Properties properties(Path file) throws IOException {
        Properties p = new Properties();
        if (Files.exists(file)) {
            try (Reader r = Files.newBufferedReader(file, UTF_8)) {
                p.load(r);
            }
        }
        return p;
    }

    static DragonPalette load(Path file) throws IOException {
        return parse(properties(file).getProperty("palette", "auto"));
    }

    void save(Path file) throws IOException {
        Properties p = properties(file);
        p.setProperty("palette", key());
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "jixue-dragon-", ".tmp");
        try {
            try (var writer = Files.newBufferedWriter(temp, UTF_8)) {
                p.store(writer, "palette = auto (resource pack, default jade), jade, violet");
            }
            Files.move(temp, file, REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
