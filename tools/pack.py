import struct
def maiden_idle(data):
    """Keep the authored mesh and first pose. Encode changes in vertex velocity."""
    magic, vertices, faces, frames = struct.unpack_from('>4sIII', data)
    stride = 3 * vertices
    start = 16 + 22 * faces
    if (magic != b'JMI1' or not 0 < vertices <= 65535 or not 0 < faces <= 125000
            or frames != 408 or len(data) != start + frames * stride * 2):
        raise ValueError('Invalid maiden idle track')

    # The first row stores absolute coordinates. Subsequent rows store signed
    # deltas. Most changes in delta are small enough for a single byte.
    row = struct.Struct(f'>{stride}h')
    packed = bytearray(b'JMI2')
    packed.extend(data[4:start + row.size])
    previous = (0,) * stride
    for offset in range(start + row.size, len(data), row.size):
        current = row.unpack_from(data, offset)
        for value, prior in zip(current, previous):
            change = value - prior
            if -127 <= change <= 127:
                packed.append(change + 127)
            else:
                # An escape is followed by the original delta, in big-endian order.
                packed.extend((255, (value >> 8) & 255, value & 255))
        previous = current
    return packed
