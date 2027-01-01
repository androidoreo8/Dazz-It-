"""Create two seconds of deterministic, nonmusical stereo test samples."""
from pathlib import Path
import struct
import sys
import wave


def create(path):
    with Path(path).open("xb") as out, wave.open(out, "wb") as audio:
        audio.setparams((2, 2, 16000, 0, "NONE", ""))
        audio.writeframes(b"".join(struct.pack("<hh", i, -i) for i in range(32000)))


if __name__ == "__main__":
    create(sys.argv[1])
