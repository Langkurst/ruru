"""Makes iosApp/Ruru/ruru-alarm.caf, the sound of Ruru's alarm notification on an iPhone.

iOS plays at most 30 seconds of a notification sound, so this is 25 seconds: a soft four-note bell
arpeggio every four seconds that grows from about half to full level. Mono, 16 kHz, made here from
sine partials (no recording, nothing to credit). It is stored as IMA4 (Apple's 4:1 ADPCM) in a CAF
file, about 210 KB instead of 800 KB as 16-bit PCM. The encoder is written out below so the script
needs nothing but Python.

    python make_alarm_sound.py ../../iosApp/Ruru/ruru-alarm.caf
"""
import math
import struct
import sys

RATE = 16000
SECONDS = 25
NOTES = [523.25, 659.25, 783.99, 1046.50]  # C5 E5 G5 C6
PARTIALS = [(1.0, 1.0, 1.0), (2.0, 0.35, 2.2), (3.01, 0.12, 3.5)]  # (ratio, level, decay speed)


def bell(freq, seconds):
    n = int(seconds * RATE)
    out = []
    for i in range(n):
        t = i / RATE
        attack = min(1.0, t / 0.004)
        s = 0.0
        for ratio, level, decay in PARTIALS:
            s += level * math.sin(2 * math.pi * freq * ratio * t) * math.exp(-t * decay * 1.6)
        out.append(s * attack)
    return out


STEPS = [
    7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45, 50, 55, 60, 66, 73,
    80, 88, 97, 107, 118, 130, 143, 157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449, 494,
    544, 598, 658, 724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066, 2272, 2499,
    2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894, 6484, 7132, 7845, 8630, 9493, 10442,
    11487, 12635, 13899, 15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767,
]
INDEX_ADJUST = [-1, -1, -1, -1, 2, 4, 6, 8]
PACKET_FRAMES = 64  # one IMA4 packet: 2 header bytes + 32 bytes of 4-bit codes = 34 bytes


def ima4_packet(samples, predictor, index):
    """Encodes 64 samples. Returns (packet bytes, predictor, step index at the end)."""
    pred = max(-32768, min(32767, predictor)) & ~0x7F  # the header keeps the top 9 bits only
    if pred > 32767 - 0x7F:
        pred = 32767 - 0x7F
    header = ((pred & 0xFFFF) | index) & 0xFFFF
    out = bytearray(struct.pack(">H", header))
    codes = []
    for x in samples:
        step = STEPS[index]
        diff = x - pred
        code = 0
        if diff < 0:
            code = 8
            diff = -diff
        delta = step >> 3
        if diff >= step:
            code |= 4
            diff -= step
            delta += step
        if diff >= step >> 1:
            code |= 2
            diff -= step >> 1
            delta += step >> 1
        if diff >= step >> 2:
            code |= 1
            delta += step >> 2
        pred += -delta if code & 8 else delta
        pred = max(-32768, min(32767, pred))
        index = max(0, min(len(STEPS) - 1, index + INDEX_ADJUST[code & 7]))
        codes.append(code)
    for i in range(0, PACKET_FRAMES, 2):
        out.append(codes[i] | (codes[i + 1] << 4))  # first sample in the low nibble
    return bytes(out), pred, index


def write_caf(path, pcm):
    """pcm: list of 16-bit ints. Writes mono IMA4 in a CAF container."""
    pcm = pcm + [0] * (-len(pcm) % PACKET_FRAMES)
    data = bytearray(struct.pack(">I", 0))  # edit count
    pred, index = 0, 0
    for i in range(0, len(pcm), PACKET_FRAMES):
        packet, pred, index = ima4_packet(pcm[i:i + PACKET_FRAMES], pred, index)
        data += packet
    desc = struct.pack(">dIIIIII", float(RATE), int.from_bytes(b"ima4", "big"), 0, 34, PACKET_FRAMES, 1, 4)
    with open(path, "wb") as f:
        f.write(b"caff" + struct.pack(">HH", 1, 0))
        f.write(b"desc" + struct.pack(">q", len(desc)) + desc)
        f.write(b"data" + struct.pack(">q", len(data)) + bytes(data))


def main(path):
    total = [0.0] * (SECONDS * RATE)
    for start in range(0, SECONDS, 4):
        # Each round gets a little louder: 0.5 at the start, 1.0 by the end.
        level = 0.5 + 0.5 * start / (SECONDS - 4)
        for k, f in enumerate(NOTES):
            at = int((start + k * 0.45) * RATE)
            for j, v in enumerate(bell(f, 1.8)):
                if at + j < len(total):
                    total[at + j] += v * level
    peak = max(abs(v) for v in total) or 1.0
    scale = 0.8 / peak
    fade = RATE // 4
    pcm = []
    for i, v in enumerate(total):
        edge = min(1.0, (len(total) - i) / fade)
        pcm.append(int(max(-1.0, min(1.0, v * scale * edge)) * 32767))
    write_caf(path, pcm)


if __name__ == "__main__":
    main(sys.argv[1])
