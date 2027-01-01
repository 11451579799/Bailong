package dev.jixue.flight;

import java.io.DataInputStream;
import java.io.IOException;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Shared immutable animation data. Each solver owns its own sampling cursors. */
final class MotionTrack {
    private final int frames, links, parts;
    private final float[] positions, rotations;

    MotionTrack(DataInputStream in, int frames, int links, int parts, float scale) throws IOException {
        this.frames = frames;
        this.links = links;
        this.parts = parts;
        int rows = 2 * frames;
        positions = new float[rows * (links + parts) * 3];
        rotations = new float[rows * parts * 4];
        Decoder decoder = new Decoder(in, frames, 3 * links + 12 * parts);
        Matrix3f matrix = new Matrix3f();
        Quaternionf q = new Quaternionf();
        int p = 0, r = 0;
        for (int row = 0; row < rows; row++) {
            decoder.nextFrame();
            for (int i = 0; i < 3 * links; i++)
                positions[p++] = decoder.value(i) * scale;
            for (int part = 0; part < parts; part++) {
                int i = 3 * links + 12 * part;
                positions[p++] = decoder.value(i) * scale;
                positions[p++] = decoder.value(i + 1) * scale;
                positions[p++] = decoder.value(i + 2) * scale;
                matrix.set(decoder.value(i + 3), decoder.value(i + 4), decoder.value(i + 5),
                        decoder.value(i + 6), decoder.value(i + 7), decoder.value(i + 8),
                        decoder.value(i + 9), decoder.value(i + 10), decoder.value(i + 11));
                q.setFromNormalized(matrix).normalize();
                rotations[r++] = q.x;
                rotations[r++] = q.y;
                rotations[r++] = q.z;
                rotations[r++] = q.w;
            }
        }
    }

    Vector3f bindPivot(int part) {
        int i = (links + part) * 3;
        return new Vector3f(positions[i], positions[i + 1], positions[i + 2]).negate()
                .rotate(rotation(4 * part, new Quaternionf()).conjugate());
    }

    private Quaternionf rotation(int i, Quaternionf out) {
        return out.set(rotations[i], rotations[i + 1], rotations[i + 2], rotations[i + 3]);
    }

    final class Cursor {
        private final Quaternionf to = new Quaternionf();
        private int a, b;
        private float fraction;

        void idle(float frame) {
            float t = frame % frames;
            if (t < 0)
                t += frames;
            int first = (int) t;
            a = frames + first % frames;
            b = frames + (first + 1) % frames;
            fraction = t - first;
        }

        void strike(float frame) {
            float t = Math.clamp(frame, 0f, frames - 1f);
            a = (int) t;
            b = Math.min(frames - 1, a + 1);
            fraction = t - a;
        }

        void pivots(Vector3f[] out) {
            for (int i = 0; i < links; i++)
                positionInto(i, out[i]);
        }

        Vector3f offsetInto(int part, Vector3f out) {
            return positionInto(links + part, out);
        }

        private Vector3f positionInto(int index, Vector3f out) {
            int i = 3 * (a * (links + parts) + index), j = 3 * (b * (links + parts) + index);
            return out.set(lerp(i, j), lerp(i + 1, j + 1), lerp(i + 2, j + 2));
        }

        private float lerp(int i, int j) {
            return org.joml.Math.fma(positions[j] - positions[i], fraction, positions[i]);
        }

        Quaternionf rotationInto(int part, Quaternionf out) {
            rotation(4 * (a * parts + part), out);
            return out.slerp(rotation(4 * (b * parts + part), to), fraction);
        }
    }

    /** Two column-major clips. TRK3 also folds signed differences. Keep just the current row and its first differences. */
    static final class Decoder {
        private final boolean folded;
        private final byte[] planes;
        private final int[] bits, delta;
        private final int frames, words;
        private int row;

        Decoder(DataInputStream in, int frames, int columns) throws IOException {
            int format = in.readInt();
            if (format != 0x54524b32 && format != 0x54524b33)
                throw new IOException("Expected TRK2 or TRK3 in flight.bin");
            folded = format == 0x54524b33;
            this.frames = frames;
            words = 2 * frames * columns;
            planes = new byte[words * 4];
            bits = new int[columns];
            delta = new int[columns];
            in.readFully(planes);
        }

        void nextFrame() {
            int frame = row % frames;
            int k = (row - frame) * bits.length + frame;
            for (int i = 0; i < bits.length; i++, k += frames) {
                int code = (planes[k] & 255) << 24 | (planes[k + words] & 255) << 16
                        | (planes[k + 2 * words] & 255) << 8 | (planes[k + 3 * words] & 255);
                if (folded)
                    code = (code >>> 1) ^ -(code & 1);
                if (frame == 0) {
                    bits[i] = code;
                    delta[i] = 0;
                } else {
                    delta[i] += code;
                    bits[i] += delta[i];
                }
            }
            row++;
        }

        float value(int column) {
            return Float.intBitsToFloat(bits[column]);
        }
    }
}
