package dev.jixue.flight;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

final class MotionStorageTest {
    @Test
    void motionAndRigAreBitExact() throws Exception {
        byte[] raw = Files.readAllBytes(Path.of("art/work/flight.bin"));
        var expected = ByteBuffer.wrap(raw);
        int parts = expected.getInt(), links = expected.getInt(), frames = expected.getInt();
        int offset = 12 + 4 * parts + 24 * links + 8;
        int columns = 3 * links + 12 * parts;
        expected.position(offset);
        try (var source = new DataInputStream(MotionStorageTest.class.getResourceAsStream("/dev/jixue/flight.bin"))) {
            if (!Arrays.equals(raw, 0, offset, source.readNBytes(offset), 0, offset))
                fail("Flight header changed");
            var decoder = new MotionTrack.Decoder(source, frames, columns);
            for (int row = 0; row < 2 * frames; row++) {
                decoder.nextFrame();
                for (int i = 0; i < columns; i++)
                    if (Float.floatToRawIntBits(decoder.value(i)) != expected.getInt())
                        fail("Changed track at frame " + row + ", column " + i);
            }
            if (!Arrays.equals(source.readAllBytes(), Arrays.copyOfRange(raw, expected.position(), raw.length)))
                fail("Rig data changed after motion track");
        }
    }

    @Test
    void rejectInvalidMagicAndTruncation() {
        reject(new byte[4]);
        reject(new byte[]{'T', 'R', 'K', '2', 1});
    }

    private static void reject(byte[] invalid) {
        assertThrows(IOException.class, () -> new MotionTrack.Decoder(
                new DataInputStream(new ByteArrayInputStream(invalid)), 2, 3));
    }
}
