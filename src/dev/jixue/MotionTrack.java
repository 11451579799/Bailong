package dev.jixue;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;

/** Decode the JAR's lossless track layout once, before creating runtime poses. */
final class MotionTrack {
    private MotionTrack() {
    }

    static DataInputStream read(DataInputStream source, int clips, int frames, int columns) throws IOException {
        source.mark(4);
        if (source.readInt() != 0x54524b32) { // TRK2
            source.reset();
            return source; // older authoring files contain the original floats
        }
        int words = clips * frames * columns;
        byte[] planes = new byte[words * 4];
        source.readFully(planes);
        byte[] raw = new byte[planes.length];
        int k = 0;
        for (int clip = 0; clip < clips; clip++) {
            for (int column = 0; column < columns; column++) {
                int value = 0, delta = 0;
                for (int frame = 0; frame < frames; frame++, k++) {
                    int code = (planes[k] & 255) << 24 | (planes[k + words] & 255) << 16
                            | (planes[k + 2 * words] & 255) << 8 | (planes[k + 3 * words] & 255);
                    if (frame == 0)
                        value = code;
                    else {
                        delta = frame == 1 ? code : delta + code;
                        value += delta;
                    }
                    int offset = ((clip * frames + frame) * columns + column) * 4;
                    raw[offset] = (byte) (value >>> 24);
                    raw[offset + 1] = (byte) (value >>> 16);
                    raw[offset + 2] = (byte) (value >>> 8);
                    raw[offset + 3] = (byte) value;
                }
            }
        }
        return new DataInputStream(new ByteArrayInputStream(raw));
    }
}
