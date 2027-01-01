package dev.jixue.flight;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.joml.Vector3f;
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
        // The solver now samples straight into the destination, including the last link at a loop boundary.
        var cursor = Flight.tracks.new Cursor();
        for (int row : new int[] {0, frames - 1, frames, frames * 2 - 1}) {
            if (row < frames)
                cursor.strike(row);
            else
                cursor.idle(row - frames);
            for (int link : new int[] {0, links - 1}) {
                int base = offset + (row * columns + link * 3) * Float.BYTES;
                var actual = cursor.positionInto(link, new Vector3f());
                for (int axis = 0; axis < 3; axis++)
                    if (actual.get(axis) != expected.getFloat(base + axis * Float.BYTES) * Flight.SIZE)
                        fail("Bad pivot at frame " + row + ", link " + link);
            }
        }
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
    void bothFormatsResetDeltaBetweenClips() throws IOException {
        for (byte version : new byte[]{'2', '3'}) {
            byte[] data = new byte[20];
            data[0] = 'T';
            data[1] = 'R';
            data[2] = 'K';
            data[3] = version;
            // Two frames per clip. First delta is -1, second is +1.
            if (version == '2')
                for (int i = 5; i < data.length; i += 4) data[i] = -1;
            else
                data[17] = 1;
            data[19] = (byte) (version == '2' ? 1 : 2);
            var decoder = new MotionTrack.Decoder(new DataInputStream(new ByteArrayInputStream(data)), 2, 1);
            for (int bits : new int[]{0, -1, 0, 1}) {
                decoder.nextFrame();
                if (Float.floatToRawIntBits(decoder.value(0)) != bits)
                    fail("Corrupted signed delta");
            }
        }
    }

    @Test
    void rejectInvalidMagicAndTruncation() {
        reject(new byte[4]);
        reject(new byte[]{'T', 'R', 'K', '2', 1});
        reject(new byte[]{'T', 'R', 'K', '3', 1});
    }

    private static void reject(byte[] invalid) {
        assertThrows(IOException.class, () -> new MotionTrack.Decoder(
                new DataInputStream(new ByteArrayInputStream(invalid)), 2, 3));
    }
}
