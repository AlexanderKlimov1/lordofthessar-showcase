"""
Скачивает сэмплы гитары и баса для музыки — Karoryfer Samples.

Гитара сперва собиралась из расстроенных пил с перегрузом (вейвшейпер и фейзер), и хозяин
проекта слышал именно «компьютер»: синтез не дотянул до инструмента, как раньше не дотянул
синтезированный рояль. Поэтому гитара и бас играют записанные ноты — тот же приём, что у
рояля заставки (`fetch_piano.py`).

Наборы — зеркало sfzinstruments на GitHub, лицензия CC0 (права не нужны, автора всё равно
указываем в `CREDITS.md` рядом с сэмплами):
- Emily Guitar Д. Смолкена (Karoryfer) — малый полуакустический «чистый» тон; берём силу
  mf и первый повтор, ноты через малую терцию от ре-бемоль большой октавы;
- Growlybass — бас-гитара с характером; взяты выдержанные ноты силы f.

Наборы уже записаны в моно (панораму нот разносит движок); стерео-файл, попись он,
сведётся в моно усреднением каналов. Промежуточные ноты движок получает сдвигом
высоты (`guitarSamples.ts`, `bassSamples.ts`).

В git сэмплы не кладутся: этот скрипт достаёт их заново на любой машине.

    python tools/fetch_guitar.py
"""
import array
import io
import os
import sys
import urllib.request
import wave

RAW = 'https://raw.githubusercontent.com/sfzinstruments/'
TARGET = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'sddnw-client', 'public', 'audio')

# Репозиторий зеркала, папка и имя файла: нота → (репозиторий, подпапка, файл).
EMILY = 'karoryfer.emilyguitar/master/notes/{}'
GROWLY = 'karoryfer.growlybass/master/sustain/{}'
INSTRUMENTS = [
    ('guitar', EMILY, 'mf', [
        'db2', 'e2', 'gb2', 'a2', 'c3', 'eb3', 'gb3', 'a3', 'c4',
        'eb4', 'gb4', 'a4', 'c5', 'eb5', 'gb5', 'a5', 'c6', 'd6',
    ]),
    ('bass', GROWLY, 'f', [
        'db2', 'e2', 'gb2', 'a2', 'c3', 'eb3', 'gb3', 'a3', 'c4', 'eb4', 'gb4', 'a4', 'c5',
    ]),
]

CREDITS = """# Гитара и бас

Сэмплы: **Karoryfer Samples** (Д. Смолкен / D. Smolken).
- Гитара: Emily Guitar (Malý Jolana) — `{notes_guitar}`.
- Бас: Growlybass — `{notes_bass}`.

Лицензия: [Creative Commons Zero 1.0](https://creativecommons.org/publicdomain/zero/1.0/) —
общественное достояние. Источник: зеркала открытых библиотек sfzinstruments на GitHub
(`sfzinstruments/karoryfer.emilyguitar`, `sfzinstruments/karoryfer.growlybass`).

Файлы не хранятся в git; их скачивает `python tools/fetch_guitar.py`.
"""


def to_mono(data: bytes) -> bytes:
    """Стерео в моно усреднением каналов: панораму нот разносит движок."""
    source = wave.open(io.BytesIO(data))
    width, channels = source.getsampwidth(), source.getnchannels()
    if channels == 1:
        return data
    frames = source.readframes(source.getnframes())
    stereo = array.array('h')
    stereo.frombytes(frames)
    mono = array.array('h', (
        (stereo[i] + stereo[i + 1]) // 2 for i in range(0, len(stereo), channels)))
    out = io.BytesIO()
    with wave.open(out, 'wb') as target:
        target.setnchannels(1)
        target.setsampwidth(width)
        target.setframerate(source.getframerate())
        target.writeframes(mono.tobytes())
    source.close()
    return out.getvalue()


def main():
    sys.stdout.reconfigure(encoding='utf-8', errors='replace')
    counts = {}
    for folder, pattern, force, names in INSTRUMENTS:
        place = os.path.join(TARGET, folder)
        os.makedirs(place, exist_ok=True)
        for name in names:
            path = os.path.join(place, f'{name}.wav')
            if os.path.exists(path) and os.path.getsize(path) > 0:
                continue
            remote = RAW + pattern.format(f'{name}_{force}_rr1.wav')
            with urllib.request.urlopen(remote, timeout=60) as response:
                mono = to_mono(response.read())
            with open(path, 'wb') as out:
                out.write(mono)
            print(f'{folder}/{name}.wav — {len(mono) // 1024} КБ', flush=True)
        counts[folder] = len(names)
    with open(os.path.join(TARGET, 'CREDITS.md'), 'w', encoding='utf-8', newline='\n') as out:
        out.write(CREDITS.format(
            notes_guitar='18 нот, сила mf', notes_bass='13 выдержанных нот, сила f'))
    print('готово:', ', '.join(f'{folder} {count} нот' for folder, count in counts.items()),
          'в', os.path.normpath(TARGET))


if __name__ == '__main__':
    main()
