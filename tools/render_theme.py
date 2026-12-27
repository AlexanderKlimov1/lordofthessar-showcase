#!/usr/bin/env python3
"""Отрисовка темы игры в WAV-файл — как она звучит из кода, а не на память.

Запускает клиент разработки и Chrome без окна, собирает в нём AmbientMusic с полной
формой истории (`journeyForm`) — та самая тема с гитарными рифами — и пишет
`docs/music/journey-theme.wav`. Меню в игре с 04.10 играет спокойную форму
(`eveningForm`), история целиком осталась только в коде (место — трейлер и победа),
поэтому послушать её иначе, чем отрисовкой, нельзя.

Спецификация настроения — «гимн космического рока» из a37b0d7/de98234: последний
вариант, в котором история звучала в меню целиком. Правки гитары в AmbientMusic
с тех пор не откатывались, так что отрисовка — тема как она есть в коде сегодня.

Запись идёт в реальном времени (~2:15): движок живой и раскладывает ноты по таймеру
браузера, поэтому сокеты DevTools ждут ответа без шума дольше обычного.

    python tools/render_theme.py            # docs/music/journey-theme.wav
    python tools/render_theme.py имена.wav  # свой файл
"""

import base64
import json
import os
import shutil
import socket
import subprocess
import sys
import tempfile
import time
import urllib.parse
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MUSIC = os.path.join(ROOT, 'docs', 'music')

CHROMES = [
    os.environ.get('SDDNW_CHROME'),
    os.path.join(os.environ.get('PROGRAMFILES', r'C:\Program Files'), 'Google', 'Chrome', 'Application', 'chrome.exe'),
    os.path.join(os.environ.get('PROGRAMFILES(X86)', r'C:\Program Files (x86)'), 'Google', 'Chrome', 'Application', 'chrome.exe'),
]

CLIENT_PORT = 5175
SECONDS = 132          # история 2:07 с хвостом реверберации — с запасом
POLL_TIMEOUT = 300     # потолок на всю запись с декодированием
CHUNK = 1_000_000      # базовых символов за один вывод из страницы

# Страница: собирает историю, пишет её MediaRecorder'ом и отдаёт WAV в base64.
# Спецификация — меню до 04.10: гитара, малый барабан, проигрыш, форма «journey».
CAPTURE = """
window.__cap = { status: 'starting' };
(async () => {
  try {
    const { AmbientMusic } = await import('/src/audio/AmbientMusic.ts');
    const { MOODS } = await import('/src/audio/musicRules.ts');
    Object.assign(MOODS.menu, {
      snare: 0.4, guitar: 0.39, guitarDrive: 0.35, guitarPattern: 'chug',
      bridge: 0.7, bridgeEvery: 16, form: 'journey',
    });
    const ctx = new AudioContext();
    await ctx.resume();
    const dest = ctx.createMediaStreamDestination();
    const rec = new MediaRecorder(dest.stream, { mimeType: 'audio/webm;codecs=opus', audioBitsPerSecond: 192000 });
    const chunks = [];
    rec.ondataavailable = (e) => { if (e.data.size) chunks.push(e.data); };
    const stopped = new Promise((resolve) => { rec.onstop = resolve; });
    rec.start(1000);
    const engine = new AmbientMusic(ctx, dest, 'menu', 1996);
    engine.start();
    window.__cap.status = 'playing';
    await new Promise((r) => setTimeout(r, %d));
    engine.stop();
    rec.stop();
    await stopped;
    window.__cap.status = 'decoding';
    const blob = new Blob(chunks, { type: 'audio/webm' });
    const buffer = await ctx.decodeAudioData(await blob.arrayBuffer());
    const ch = Math.min(2, buffer.numberOfChannels), sr = buffer.sampleRate, n = buffer.length;
    const bytes = 44 + n * ch * 2;
    const view = new DataView(new ArrayBuffer(bytes));
    const str = (o, s) => { for (let i = 0; i < s.length; i++) view.setUint8(o + i, s.charCodeAt(i)); };
    str(0, 'RIFF'); view.setUint32(4, bytes - 8, true); str(8, 'WAVE');
    str(12, 'fmt '); view.setUint32(16, 16, true); view.setUint16(20, 1, true);
    view.setUint16(22, ch, true); view.setUint32(24, sr, true);
    view.setUint32(28, sr * ch * 2, true); view.setUint16(32, ch * 2, true); view.setUint16(34, 16, true);
    str(36, 'data'); view.setUint32(40, n * ch * 2, true);
    const chans = []; for (let c = 0; c < ch; c++) chans.push(buffer.getChannelData(c));
    let off = 44;
    for (let i = 0; i < n; i++) for (let c = 0; c < ch; c++) {
      const s = Math.max(-1, Math.min(1, chans[c][i]));
      view.setInt16(off, s < 0 ? s * 0x8000 : s * 0x7FFF, true); off += 2;
    }
    const u8 = new Uint8Array(view.buffer);
    let bin = ''; const CS = 0x8000;
    for (let i = 0; i < u8.length; i += CS) bin += String.fromCharCode.apply(null, u8.subarray(i, i + CS));
    window.__cap.b64 = btoa(bin);
    window.__cap.seconds = buffer.duration;
    window.__cap.status = 'done';
  } catch (e) {
    window.__cap.status = 'error: ' + (e && e.stack || e);
  }
})();
'ok'
""" % (SECONDS * 1000)


class Socket:
    """Ровно столько WebSocket, сколько нужно протоколу DevTools; тишина в записи — не обрыв."""

    def __init__(self, url):
        parts = urllib.parse.urlparse(url)
        self.sock = socket.create_connection((parts.hostname, parts.port), timeout=POLL_TIMEOUT + 60)
        key = base64.b64encode(os.urandom(16)).decode('ascii')
        self.sock.sendall((
            f'GET {parts.path} HTTP/1.1\r\nHost: {parts.hostname}:{parts.port}\r\n'
            f'Upgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: {key}\r\n'
            'Sec-WebSocket-Version: 13\r\n\r\n').encode('ascii'))
        head = b''
        while b'\r\n\r\n' not in head:
            chunk = self.sock.recv(4096)
            if not chunk:
                raise SystemExit('Chrome закрыл соединение DevTools, не ответив.')
            head += chunk
        if b' 101 ' not in head.split(b'\r\n', 1)[0]:
            raise SystemExit('Chrome не принял соединение DevTools: ' + head.split(b'\r\n', 1)[0].decode())
        self.buffer = head.split(b'\r\n\r\n', 1)[1]

    def send(self, text):
        payload = text.encode('utf-8')
        mask = os.urandom(4)
        head = bytes([0x81])
        if len(payload) < 126:
            head += bytes([0x80 | len(payload)])
        elif len(payload) < 65536:
            head += bytes([0x80 | 126]) + len(payload).to_bytes(2, 'big')
        else:
            head += bytes([0x80 | 127]) + len(payload).to_bytes(8, 'big')
        masked = bytes(b ^ mask[i % 4] for i, b in enumerate(payload))
        self.sock.sendall(head + mask + masked)

    def _read(self, n):
        while len(self.buffer) < n:
            chunk = self.sock.recv(1 << 20)
            if not chunk:
                raise SystemExit('Chrome оборвал соединение DevTools.')
            self.buffer += chunk
        data, self.buffer = self.buffer[:n], self.buffer[n:]
        return data

    def receive(self):
        message = b''
        while True:
            b0, b1 = self._read(2)
            length = b1 & 0x7F
            if length == 126:
                length = int.from_bytes(self._read(2), 'big')
            elif length == 127:
                length = int.from_bytes(self._read(8), 'big')
            payload = self._read(length)
            opcode = b0 & 0x0F
            if opcode == 0x8:
                raise SystemExit('Chrome закрыл соединение DevTools.')
            if opcode in (0x1, 0x0):
                message += payload
                if b0 & 0x80:
                    return message.decode('utf-8')


class DevTools:
    """Команды DevTools по одной: ответ узнаётся по номеру, события по пути пропускаются."""

    def __init__(self, url):
        self.socket = Socket(url)
        self.next_id = 0

    def call(self, method, **params):
        self.next_id += 1
        self.socket.send(json.dumps({'id': self.next_id, 'method': method, 'params': params}))
        while True:
            answer = json.loads(self.socket.receive())
            if answer.get('id') == self.next_id:
                if 'error' in answer:
                    raise SystemExit(f'{method}: {answer["error"]}')
                return answer.get('result', {})

    def js(self, expression):
        result = self.call('Runtime.evaluate', expression=expression, returnByValue=True)
        if 'exceptionDetails' in result:
            raise SystemExit('Ошибка в странице: ' + json.dumps(result['exceptionDetails'], ensure_ascii=False)[:400])
        return result.get('result', {}).get('value')


def chrome_path():
    for path in CHROMES:
        if path and os.path.exists(path):
            return path
    raise SystemExit('Не нашёл ни Chrome, ни Edge: задайте путь переменной SDDNW_CHROME.')


def free_port():
    with socket.socket() as probe:
        probe.bind(('127.0.0.1', 0))
        return probe.getsockname()[1]


def page_socket(port):
    """Адрес DevTools открытой вкладки: Chrome поднимается не мгновенно, поэтому ждём."""
    deadline = time.time() + 30
    while time.time() < deadline:
        try:
            targets = json.loads(urllib.request.urlopen(f'http://127.0.0.1:{port}/json/list', timeout=2).read())
            pages = [t for t in targets if t.get('type') == 'page' and t.get('webSocketDebuggerUrl')]
            if pages:
                return pages[0]['webSocketDebuggerUrl']
        except OSError:
            pass
        time.sleep(0.3)
    raise SystemExit('Chrome не открыл вкладку для DevTools.')


def start_client():
    """Клиент разработки на своём порту; чужой (5173) не трогаем. Возвращает процесс или None."""
    with socket.socket() as probe:
        probe.settimeout(0.3)
        if probe.connect_ex(('127.0.0.1', CLIENT_PORT)) == 0:
            return None
    proc = subprocess.Popen(
        ['cmd', '/c', 'npm', 'run', 'dev', '--', '--port', str(CLIENT_PORT), '--strictPort'],
        cwd=os.path.join(ROOT, 'sddnw-client'), stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
        creationflags=subprocess.CREATE_NEW_PROCESS_GROUP)
    deadline = time.time() + 90
    while time.time() < deadline:
        try:
            if urllib.request.urlopen(f'http://127.0.0.1:{CLIENT_PORT}/', timeout=2).status == 200:
                return proc
        except OSError:
            pass
        time.sleep(0.5)
    stop_client(proc)
    raise SystemExit(f'Клиент разработки не поднялся на порту {CLIENT_PORT} за 90 с.')


def stop_client(proc):
    if not proc:
        return
    subprocess.run(['taskkill', '/T', '/F', '/PID', str(proc.pid)], capture_output=True)


def main():
    target = sys.argv[1] if len(sys.argv) > 1 else os.path.join(MUSIC, 'journey-theme.wav')
    client = start_client()
    port = free_port()
    profile = tempfile.mkdtemp(prefix='sddnw-theme-')
    chrome = subprocess.Popen([
        chrome_path(), '--headless=new', f'--remote-debugging-port={port}',
        f'--user-data-dir={profile}', '--window-size=1280,800',
        '--autoplay-policy=no-user-gesture-required',
        '--no-first-run', '--no-default-browser-check',
        'about:blank'], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    try:
        tools = DevTools(page_socket(port))
        tools.call('Page.enable')
        tools.call('Page.navigate', url=f'http://127.0.0.1:{CLIENT_PORT}/')
        time.sleep(4)  # приложение поднимается; для импорта модулей достаточно страницы
        tools.js(CAPTURE)
        deadline = time.time() + POLL_TIMEOUT
        while True:
            status = tools.js('window.__cap && window.__cap.status') or 'нет страницы'
            if status == 'done':
                break
            if str(status).startswith('error'):
                raise SystemExit('Запись не удалась: ' + str(status))
            if time.time() > deadline:
                raise SystemExit(f'Не дождались конца записи, статус {status}.')
            print(f'  … {status}', flush=True)
            time.sleep(3)
        seconds = tools.js('window.__cap.seconds')
        size = tools.js('window.__cap.b64.length')
        with open(target, 'wb') as out:
            for start in range(0, size, CHUNK):
                out.write(base64.b64decode(tools.js(f'window.__cap.b64.slice({start}, {start + CHUNK})')))
        print(f'Готово: {target} — {seconds:.1f} с, {os.path.getsize(target) / 1e6:.1f} МБ')
    finally:
        chrome.terminate()
        try:
            chrome.wait(timeout=10)
        except subprocess.TimeoutExpired:
            chrome.kill()
        shutil.rmtree(profile, ignore_errors=True)
        stop_client(client)


if __name__ == '__main__':
    main()
