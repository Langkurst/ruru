"""Makes iosApp/Ruru/ruru-alarm.wav, the sound of Ruru's alarm notification on an iPhone.

iOS plays at most 30 seconds of a notification sound, so this is 25 seconds: a soft four-note bell
arpeggio every four seconds that grows from about half to full level. Mono, 16-bit, 16 kHz, made
here from sine partials (no recording, nothing to credit).

    python make_alarm_sound.py ../../iosApp/Ruru/ruru-alarm.wav
"""
import math
import struct
import sys
import wave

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
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        frames = bytearray()
        for i, v in enumerate(total):
            edge = min(1.0, (len(total) - i) / fade)
            frames += struct.pack("<h", int(max(-1.0, min(1.0, v * scale * edge)) * 32767))
        w.writeframes(bytes(frames))


if __name__ == "__main__":
    main(sys.argv[1])
