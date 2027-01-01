"""Lossless on-disk encoding of authored motion tracks for the mod JAR."""
import struct


def encode_tracks(data, offset, clips, frames, columns):
    count = clips * frames * columns
    end = offset + count * 4
    if end > len(data) or frames < 2:
        raise ValueError('Invalid motion track layout')
    words = struct.unpack_from(f'>{count}I', data, offset)
    encoded = []
    for clip in range(clips):
        base = clip * frames * columns
        for column in range(columns):
            samples = words[base + column:base + frames * columns:columns]
            previous = samples[0]
            delta = (samples[1] - previous) & 0xffffffff
            encoded.extend((previous, delta))
            previous = samples[1]
            # Differencing the bits is reversible modulo 2**32, including
            # the sign bit. Byte planes expose the slow-changing upper bytes
            # to the JAR's existing DEFLATE compressor.
            for value in samples[2:]:
                next_delta = (value - previous) & 0xffffffff
                encoded.append((next_delta - delta) & 0xffffffff)
                previous, delta = value, next_delta
    # ZigZag makes both signs of small second differences share zero upper bytes.
    folded = (((v << 1) ^ -(v >> 31)) & 0xffffffff for v in encoded)
    packed = struct.pack(f'>{count}I', *folded)
    return data[:offset] + b'TRK3' + b''.join(packed[i::4] for i in range(4)) + data[end:]


def flight(data):
    parts, links, frames = struct.unpack_from('>3i', data)
    profile = 12 + 4 * parts + 16 * links
    if data[profile:profile + 4] != b'FORM':
        raise ValueError('Missing flight profile')
    return encode_tracks(data, profile + 8 + 8 * links, 2, frames, 3 * links + 12 * parts)
