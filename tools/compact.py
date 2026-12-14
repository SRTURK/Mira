"""Lossless, build-time sharing between the two original N7 graphs."""
from hashlib import sha256
from struct import pack


def model_delta(source, target):
    # The flatbuffers have different graph layouts but share large tensor ranges.
    anchors = {source[i:i+32]: i for i in range(0, len(source)-32, 256)}
    patch = bytearray(b'MDL1' + sha256(target).digest() + pack('>i', len(target)))
    start = i = 0
    while i + 32 <= len(target):
        pos = anchors.get(target[i:i+32])
        if pos is None:
            i += 4
            continue
        left = 0
        while left < min(i-start, pos) and target[i-left-1] == source[pos-left-1]:
            left += 1
        if start < i-left:
            patch.extend(pack('>i', -(i-left-start)))
            patch.extend(target[start:i-left])
        end = 32
        limit = min(len(source)-pos, len(target)-i)
        for step in (65536, 1024, 32, 1):
            while end+step <= limit and source[pos+end:pos+end+step] == target[i+end:i+end+step]:
                end += step
        patch.extend(pack('>ii', end+left, pos-left))
        start = i+end
        i = (start+3) & ~3
    if start < len(target):
        patch.extend(pack('>i', start-len(target)))
        patch.extend(target[start:])
    return patch
