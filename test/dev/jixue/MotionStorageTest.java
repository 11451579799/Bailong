package dev.jixue;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Verify the packed resource against the original authoring data, including the old format. */
final class MotionStorageTest {
    static void run() throws Exception {
        byte[] flight = Files.readAllBytes(Path.of("art/work/flight.bin"));
        var header = ByteBuffer.wrap(flight);
        int parts = header.getInt(), links = header.getInt(), frames = header.getInt();
        verify("flight", flight, 12 + 4 * parts + 24 * links + 8, 2, frames, 3 * links + 12 * parts);
    }

    private static void verify(String name, byte[] raw, int offset, int clips, int frames, int columns)
            throws Exception {
        byte[] packed;
        try (var resource = MotionStorageTest.class.getResourceAsStream(name + ".bin")) {
            packed = resource.readAllBytes();
        }
        int end = offset + clips * frames * columns * 4;
        if (!Arrays.equals(raw, 0, offset, packed, 0, offset))
            throw new AssertionError(name + " header changed");
        try (var source = new DataInputStream(new ByteArrayInputStream(packed, offset, packed.length - offset))) {
            var track = MotionTrack.read(source, clips, frames, columns);
            if (!Arrays.equals(track.readNBytes(end - offset), Arrays.copyOfRange(raw, offset, end)))
                throw new AssertionError(name + " track changed");
            if (!Arrays.equals(source.readAllBytes(), Arrays.copyOfRange(raw, end, raw.length)))
                throw new AssertionError(name + " trailing data changed");
        }
        try (var legacy = new DataInputStream(new ByteArrayInputStream(raw, offset, raw.length - offset))) {
            if (MotionTrack.read(legacy, clips, frames, columns) != legacy
                    || !Arrays.equals(legacy.readAllBytes(), Arrays.copyOfRange(raw, offset, raw.length)))
                throw new AssertionError(name + " legacy track changed");
        }
        System.out.println(name + ": " + (end - offset) + " track bytes identical");
    }
}
