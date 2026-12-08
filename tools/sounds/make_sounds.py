"""
Genera i suoni dell'app (attivazione, chiusura, "sto pensando") come WAV in app/src/main/res/raw.

Sintesi additiva morbida + shimmer + riverbero a convoluzione con risposta all'impulso sintetica:
suoni "d'ambiente", caldi e senza attacchi duri. Gira con solo numpy:

    python3 tools/sounds/make_sounds.py [cartella_anteprime]
"""

import os
import sys
import wave

import numpy as np

SR = 48_000
RNG = np.random.default_rng(42)
OUT = os.path.join(os.path.dirname(__file__), "..", "..", "app", "src", "main", "res", "raw")


def midi(n):
    return 440.0 * 2 ** ((n - 69) / 12)


def t_axis(seconds):
    return np.arange(int(seconds * SR)) / SR


def env_adsr(n, attack, decay, curve=1.0, release=0.08):
    t = np.arange(n) / SR
    a = np.clip(t / max(attack, 1e-4), 0, 1)
    a = 0.5 - 0.5 * np.cos(np.pi * a)  # attacco a coseno, morbidissimo
    e = a * np.exp(-np.maximum(t - attack, 0) / decay) ** curve
    # chiusura dolce: niente "click" quando la nota finisce
    r = min(int(release * SR), n)
    e[n - r :] *= 0.5 + 0.5 * np.cos(np.linspace(0, np.pi, r))
    return e


def lowpass(x, cutoff):
    """Filtro passa-basso a 2 poli (one-pole in cascata), cutoff costante o array."""
    c = np.broadcast_to(np.asarray(cutoff, dtype=float), x.shape)
    k = 1 - np.exp(-2 * np.pi * c / SR)
    y1 = np.zeros_like(x)
    y2 = np.zeros_like(x)
    a = b = 0.0
    for i in range(len(x)):
        a += k[i] * (x[i] - a)
        b += k[i] * (a - b)
        y2[i] = b
    return y2


def voice(f, seconds, attack, decay, bright=0.25, detune=0.0035, glide=0.0):
    """Una "voce" morbida: tre oscillatori leggermente stonati + armoniche che si spengono presto."""
    t = t_axis(seconds)
    n = len(t)
    # piccolo glissando iniziale verso l'alto: da' il senso di "sbocciare"
    g = 1 - glide * np.exp(-t / 0.05)
    phase = 2 * np.pi * np.cumsum(f * g) / SR
    x = (
        np.sin(phase)
        + 0.55 * np.sin(phase * (1 + detune) + 1.3)
        + 0.55 * np.sin(phase * (1 - detune) + 2.1)
    )
    x += bright * np.sin(2 * phase) * np.exp(-t / (decay * 0.35))
    x += bright * 0.4 * np.sin(3 * phase + 0.5) * np.exp(-t / (decay * 0.2))
    return x * env_adsr(n, attack, decay)


def bell(f, seconds, decay, index=1.6, ratio=2.0):
    """Campanella FM molto morbida (rapporto armonico, indice che si spegne)."""
    t = t_axis(seconds)
    idx = index * np.exp(-t / (decay * 0.3))
    x = np.sin(2 * np.pi * f * t + idx * np.sin(2 * np.pi * f * ratio * t))
    return x * env_adsr(len(t), 0.004, decay)


def air(seconds, peak, f_from, f_to, gain):
    """Soffio d'aria filtrato che si apre (il "whoosh" iniziale)."""
    t = t_axis(seconds)
    noise = RNG.standard_normal(len(t))
    cutoff = f_from * (f_to / f_from) ** np.clip(t / peak, 0, 1)
    shaped = lowpass(noise, cutoff) - lowpass(noise, cutoff * 0.25)
    e = np.sin(np.pi * np.clip(t / (peak * 2), 0, 1)) ** 2
    return shaped * e * gain


def place(buf, x, at):
    i = int(at * SR)
    end = min(len(buf), i + len(x))
    buf[i:end] += x[: end - i]


def impulse_response(seconds, decay, damp_from, damp_to, predelay=0.012):
    """Risposta all'impulso di una "sala" morbida: rumore che decade e si scurisce col tempo."""
    t = t_axis(seconds)
    noise = RNG.standard_normal(len(t))
    cutoff = damp_from * (damp_to / damp_from) ** (t / seconds)
    ir = lowpass(noise, cutoff) * np.exp(-t / decay)
    # prime riflessioni
    for d, g in [(0.007, 0.5), (0.013, 0.35), (0.021, 0.25), (0.029, 0.2)]:
        ir[int(d * SR)] += g * 3
    ir = np.concatenate([np.zeros(int(predelay * SR)), ir])
    return ir / np.sqrt(np.sum(ir**2))


def convolve(x, ir):
    n = len(x) + len(ir) - 1
    size = 1 << (n - 1).bit_length()
    y = np.fft.irfft(np.fft.rfft(x, size) * np.fft.rfft(ir, size), size)[:n]
    return y


def finish(dry, wet_amount, ir, total, fade=0.12, level_db=-3.0):
    wet = convolve(dry, ir)
    out = np.zeros(int(total * SR))
    place(out, dry, 0)
    place(out, wet * wet_amount, 0)
    # niente bassi inutili (sugli occhiali fanno solo fango) e niente DC
    out = out - lowpass(out, 140)
    peak = np.max(np.abs(out)) or 1
    out = out / peak * 10 ** (level_db / 20)
    f = int(fade * SR)
    out[-f:] *= np.linspace(1, 0, f) ** 2
    return out


def loop_finish(x, level_db):
    """Per il suono in loop: niente fade, stesso livello all'inizio e alla fine."""
    x = x - lowpass(x, 140)
    peak = np.max(np.abs(x)) or 1
    return x / peak * 10 ** (level_db / 20)


def write(name, x, preview_dir=None):
    os.makedirs(OUT, exist_ok=True)
    pcm = (np.clip(x, -1, 1) * 32767).astype("<i2")
    path = os.path.join(OUT, name + ".wav")
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(pcm.tobytes())
    print(f"{name}: {len(x) / SR:.2f}s -> {path}")
    if preview_dir:
        os.makedirs(preview_dir, exist_ok=True)
        with wave.open(os.path.join(preview_dir, name + ".wav"), "wb") as w:
            w.setnchannels(1)
            w.setsampwidth(2)
            w.setframerate(SR)
            w.writeframes(pcm.tobytes())


# ---------------------------------------------------------------------- Aura (predefinito)
# Un respiro d'aria che si apre in un accordo luminoso (Mi maggiore con nona), note che
# entrano a cascata verso l'alto, coda lunga e avvolgente.


def aura_listen():
    hall = impulse_response(2.2, 0.5, 5500, 1400)
    dry = np.zeros(int(1.6 * SR))
    place(dry, air(0.45, 0.15, 500, 6000, 0.18), 0.0)
    for k, (n, at, g) in enumerate([(64, 0.05, 0.55), (71, 0.09, 0.42), (76, 0.13, 0.38), (80, 0.17, 0.30), (83, 0.21, 0.22)]):
        place(dry, voice(midi(n), 1.3, 0.035, 0.42 - k * 0.03, bright=0.18, glide=0.02) * g, at)
    place(dry, bell(midi(88), 1.0, 0.35, index=1.2) * 0.12, 0.22)
    return finish(dry, 0.45, hall, 2.2)


def aura_done():
    hall = impulse_response(1.6, 0.42, 7000, 1500)
    dry = np.zeros(int(1.0 * SR))
    # "ricevuto": due note che scendono e si posano, piu' corte e piu' piano
    place(dry, voice(midi(83), 0.8, 0.012, 0.16, bright=0.2) * 0.45, 0.0)
    place(dry, voice(midi(76), 0.9, 0.015, 0.30, bright=0.15) * 0.5, 0.075)
    place(dry, voice(midi(64), 0.9, 0.03, 0.35, bright=0.05) * 0.25, 0.075)
    return finish(dry, 0.45, hall, 1.5, level_db=-6.0)


def aura_think():
    # 3.2 s in loop: un pad leggerissimo che "respira", con scintille sparse.
    L = 3.2
    t = t_axis(L)
    breath = 0.55 + 0.45 * np.sin(2 * np.pi * t / L - np.pi / 2) ** 2  # periodo intero = loop pulito
    x = np.zeros(len(t))
    for n, g in [(64, 0.5), (71, 0.35), (76, 0.25)]:
        f = midi(n)
        # frequenze arrotondate a multipli di 1/L: il loop non fa "click"
        f = round(f * L) / L
        x += g * (np.sin(2 * np.pi * f * t) + 0.5 * np.sin(2 * np.pi * (f + 1 / L) * t + 1.0))
    x *= breath
    # scintille: campanelle morbidissime, ripetute in modo circolare
    sparks = np.zeros(len(t))
    for at, n in [(0.4, 88), (1.55, 83), (2.5, 91)]:
        b = bell(midi(n), 1.2, 0.25, index=0.6) * 0.18
        i = int(at * SR)
        for k in range(len(b)):
            sparks[(i + k) % len(t)] += b[k]
    x = x + sparks
    # riverbero circolare (avvolto sul loop) per una coda continua
    ir = impulse_response(1.5, 0.5, 6000, 1500)
    wet = convolve(np.tile(x, 2), ir)[len(t) : 2 * len(t)]
    return loop_finish(x * 0.6 + wet * 0.8, level_db=-14.0)


# ---------------------------------------------------------------------- Velluto (piu' caldo)


def velluto_listen():
    hall = impulse_response(2.4, 0.55, 4500, 1000)
    dry = np.zeros(int(1.6 * SR))
    place(dry, air(0.5, 0.2, 300, 3500, 0.14), 0.0)
    for n, at, g in [(57, 0.04, 0.6), (64, 0.1, 0.45), (69, 0.16, 0.38), (73, 0.22, 0.3)]:
        place(dry, voice(midi(n), 1.4, 0.05, 0.5, bright=0.1, detune=0.005, glide=0.015) * g, at)
    return finish(dry, 0.5, hall, 2.3)


def velluto_done():
    hall = impulse_response(1.6, 0.45, 5000, 1100)
    dry = np.zeros(int(1.0 * SR))
    place(dry, voice(midi(73), 0.8, 0.015, 0.2, bright=0.1) * 0.45, 0.0)
    place(dry, voice(midi(69), 0.9, 0.02, 0.35, bright=0.08) * 0.5, 0.08)
    return finish(dry, 0.5, hall, 1.5, level_db=-6.0)


def velluto_think():
    L = 3.2
    t = t_axis(L)
    breath = 0.5 + 0.5 * np.sin(2 * np.pi * t / L - np.pi / 2) ** 2
    x = np.zeros(len(t))
    for n, g in [(57, 0.5), (64, 0.35), (69, 0.22)]:
        f = round(midi(n) * L) / L
        x += g * (np.sin(2 * np.pi * f * t) + 0.5 * np.sin(2 * np.pi * (f + 1 / L) * t + 0.7))
    x *= breath
    ir = impulse_response(1.5, 0.5, 4000, 1000)
    wet = convolve(np.tile(x, 2), ir)[len(t) : 2 * len(t)]
    return loop_finish(x * 0.6 + wet * 0.8, level_db=-14.0)


if __name__ == "__main__":
    preview = sys.argv[1] if len(sys.argv) > 1 else None
    write("aura_listen", aura_listen(), preview)
    write("aura_done", aura_done(), preview)
    write("aura_think", aura_think(), preview)
    write("velluto_listen", velluto_listen(), preview)
    write("velluto_done", velluto_done(), preview)
    write("velluto_think", velluto_think(), preview)
