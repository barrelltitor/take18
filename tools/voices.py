"""Regenerate the bundled 48 kHz mono PCM from Tone.js Salamander MP3s.
Run from project root with Python, numpy, scipy, ffmpeg. See THIRD_PARTY_NOTICES.md for attribution.
"""
import hashlib
from pathlib import Path
import subprocess
from urllib.request import urlretrieve
import numpy as np
from scipy.signal import butter, sosfilt, resample_poly

rate = 48000
out = Path("src/main/resources/metronome")
cache = Path("build/tones")
for directory in (out, cache):
    directory.mkdir(parents=True, exist_ok=True)

def save(name, y, attack, release):
    y = y.copy()
    y[:attack] *= np.linspace(0, 1, attack)
    y[-release:] *= np.cos(np.linspace(0, np.pi/2, release))**2
    np.rint(y * (26500 / np.max(abs(y)))).astype("<i2").tofile(out / (name + ".pcm"))

# Original C5, G4 and E4 click pitches. Shift the two lower recordings up one semitone.
for name, digest, length in [
    ("C5","2f5b0f7422063010fb379e684bfdf2daa3911dcd2251413d79fa2a53029fdc30",.56),
    ("Fs4","613652f5c96e35736ce6a46bc4ddb6ba1076d1fb16a35a4c22c14e67efdde57c",.50),
    ("Ds4","663e8bb3e2d0fa23a30526dcd7ab0e42609c193c07025647ef46badcf81ec211",.28)]:
    path = cache / (name+".mp3")
    if not path.exists():
        urlretrieve("https://tonejs.github.io/audio/salamander/"+path.name, path)
    assert hashlib.sha256(path.read_bytes()).hexdigest() == digest
    raw = subprocess.check_output(["ffmpeg","-v","error","-i",str(path),"-ac","1","-ar",str(rate),"-t","1","-f","f32le","-"])
    x = np.frombuffer(raw,"<f4")
    x = x[max(0,np.argmax(abs(x)>.01*abs(x).max())-24):]
    if name != "C5":
        x = resample_poly(x, 1000, 1059)
    t = np.arange(int(rate*length))/rate
    save(name, x[:len(t)]*np.exp(-2.2*t), 32, int(len(t)*.43))

rng = np.random.default_rng(815)
t = np.arange(int(rate*.34))/rate
def noise(lo, hi):
    return sosfilt(butter(2,[lo,hi],fs=rate,btype="bandpass",output="sos"),rng.normal(size=len(t)))
def skin(freq, sweep, decay):
    p = 2*np.pi*freq*t + sweep*(1-np.exp(-95*t))
    return (np.sin(p)+.36*np.sin(1.59*p)*np.exp(-14*t)+.18*np.sin(2.12*p))*np.exp(-decay*t)

save("kick",np.tanh(1.5*skin(66,13,16))+.19*noise(1400,5400)*np.exp(-170*t),18,2400)
save("snare",np.tanh(.94*skin(184,3,28)+.8*noise(950,10500)*np.exp(-21*t)),14,2200)
for i, hz in enumerate([106,148,212]):
    save("tom"+str(i),skin(hz,4,13+i*2)+.18*noise(900,4300)*np.exp(-95*t),24,3600)
metal = sum(np.sign(np.sin(2*np.pi*h*t)) for h in (3180,4211,5256,7310,8309,10350))
hat = noise(6400,15600)+.08*metal
for name, decay, size in [("hat",49,6200),("open",16,15200)]:
    save(name,(np.tanh(hat*1.6)*np.exp(-decay*t))[:size],12,1200)
