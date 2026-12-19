package dev.setsu;
import java.io.*;
final class MotionTrack {
    static final int IDLE_RAW=0x4a4d4931, IDLE_PACKED=0x4a4d4932;
    static short[][] idle(DataInputStream in, int format, int frames, int columns) throws IOException {
        if (format != IDLE_RAW && format != IDLE_PACKED)
            throw new IOException("Unknown maiden idle format");
        short[][] samples = new short[frames][columns];
        short[] velocity = new short[columns];
        for (int j = 0; j < columns; j++)
            samples[0][j] = in.readShort();
        for (int frame = 1; frame < frames; frame++) {
            short[] previous = samples[frame - 1];
            short[] current = samples[frame];
            for (int j = 0; j < columns; j++) {
                int code = format == IDLE_PACKED ? in.readUnsignedByte() : 255;
                velocity[j] = code == 255 ? in.readShort() : (short) (velocity[j] + code - 127);
                current[j] = (short) (previous[j] + velocity[j]);
            }
        }
        if (in.read() != -1)
            throw new IOException("Unexpected maiden idle data");
        return samples;
    }
}
