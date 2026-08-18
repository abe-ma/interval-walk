"""Generate the beep cue WAV files used by the interval walk app.

Run once with: python3 scripts/generate_beeps.py
Writes beep_fast.wav (uptempo cue for switching to fast walk) and
beep_normal.wav (calm cue for switching to normal walk) into
app/src/main/res/raw/.
"""
import math
import os
import struct
import wave

SAMPLE_RATE = 44100
OUT_DIR = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "res", "raw")


def make_tone(freq, duration_ms, amplitude=0.6, fade_ms=15):
    n = int(SAMPLE_RATE * duration_ms / 1000)
    fade_n = max(1, int(SAMPLE_RATE * fade_ms / 1000))
    samples = []
    for i in range(n):
        t = i / SAMPLE_RATE
        env = 1.0
        if i < fade_n:
            env = i / fade_n
        elif i > n - fade_n:
            env = (n - i) / fade_n
        samples.append(amplitude * env * math.sin(2 * math.pi * freq * t))
    return samples


def make_silence(duration_ms):
    return [0.0] * int(SAMPLE_RATE * duration_ms / 1000)


def write_wav(path, samples):
    with wave.open(path, "w") as f:
        f.setnchannels(1)
        f.setsampwidth(2)
        f.setframerate(SAMPLE_RATE)
        frames = bytearray()
        for s in samples:
            v = int(max(-1.0, min(1.0, s)) * 32767)
            frames += struct.pack("<h", v)
        f.writeframes(bytes(frames))


def main():
    os.makedirs(OUT_DIR, exist_ok=True)

    # Calm single tone for switching to normal (slow) walk.
    normal_samples = make_tone(440, 750, amplitude=0.5, fade_ms=60)
    write_wav(os.path.join(OUT_DIR, "beep_normal.wav"), normal_samples)

    # Uptempo ascending triple beep for switching to fast walk.
    fast_samples = (
        make_tone(660, 110, amplitude=0.6, fade_ms=8) + make_silence(50)
        + make_tone(880, 110, amplitude=0.6, fade_ms=8) + make_silence(50)
        + make_tone(1046, 160, amplitude=0.65, fade_ms=8)
    )
    write_wav(os.path.join(OUT_DIR, "beep_fast.wav"), fast_samples)

    # Mellow descending two-note chime for the total-time-up workout completion cue.
    finish_samples = (
        make_tone(392.0, 220, amplitude=0.5, fade_ms=30) + make_silence(40)
        + make_tone(261.63, 340, amplitude=0.5, fade_ms=50)
    )
    write_wav(os.path.join(OUT_DIR, "beep_finish.wav"), finish_samples)

    print("wrote", OUT_DIR)


if __name__ == "__main__":
    main()
