package dev.jixue;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

final class MotionStorageTest {
    static void run() throws Exception {
        byte[] raw = Files.readAllBytes(Path.of("art/work/flight.bin"));
        var expected = ByteBuffer.wrap(raw);
        int parts = expected.getInt(), links = expected.getInt(), frames = expected.getInt();
        int offset = 12 + 4 * parts + 24 * links + 8;
        int columns = 3 * links + 12 * parts;
        expected.position(offset);
        try (var source = new DataInputStream(MotionStorageTest.class.getResourceAsStream("flight.bin"))) {
            if (!Arrays.equals(raw, 0, offset, source.readNBytes(offset), 0, offset))
                throw new AssertionError("Flight header changed");
            var decoder = new MotionTrack.Decoder(source, frames, columns);
            for (int row = 0; row < 2 * frames; row++) {
                decoder.nextFrame();
                for (int i = 0; i < columns; i++)
                    if (Float.floatToRawIntBits(decoder.value(i)) != expected.getInt())
                        throw new AssertionError("Changed track at frame " + row + ", column " + i);
            }
            if (!Arrays.equals(source.readAllBytes(), Arrays.copyOfRange(raw, expected.position(), raw.length)))
                throw new AssertionError("Rig data changed after motion track");
        }
        reject(new byte[4]);
        reject(new byte[]{'T', 'R', 'K', '2', 1});
        System.out.println("flight: " + (expected.position() - offset) + " track bytes identical");
    }

    private static void reject(byte[] invalid) throws Exception {
        try (var stream = new DataInputStream(new ByteArrayInputStream(invalid))) {
            new MotionTrack.Decoder(stream, 2, 3);
            throw new AssertionError("Invalid motion data accepted");
        } catch (IOException expected) {
            // Bad magic and truncated planes must both fail at load time.
        }
    }
}
