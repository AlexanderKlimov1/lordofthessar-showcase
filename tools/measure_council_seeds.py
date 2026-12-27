# -*- coding: utf-8 -*-
"""Замер зёрен для проверки совета (п. 3) — почему: см. tools/regress.py, 13.9.

Прогон regress больше не избирает правителя на зерне 909100: срок предложения лидеров
вырос с 25 до 30 ходов, и партия трёх ИИ пошла иначе. Скрипт гонит ту же сцену
(наблюдатель, трое ИИ, малая галактика, без событий) на соседних зернах и печатает,
избирает ли кто-то две трети и на каком ходу. Вход — администратором из admin.txt,
как в regress: без пропуска учётной записи партию не создать (п. 3.1).
Запуск: python tools/measure_council_seeds.py 909101 909102 ...
"""
import io
import json
import os
import sys
import threading
import time
import urllib.request

BASE = 'http://localhost:8080'


def call(method, path, body=None, account_token=None):
    data = json.dumps(body).encode('utf-8') if body is not None else None
    headers = {'Content-Type': 'application/json', 'Accept-Language': 'ru'}
    if account_token:
        headers['X-Account-Token'] = account_token
    req = urllib.request.Request(BASE + path, data=data, method=method, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=600) as resp:
            text = resp.read().decode('utf-8')
            # Удаление партии отвечает пустым телом — это не ошибка.
            return json.loads(text) if text else None
    except urllib.error.HTTPError as err:
        return {'ERROR': err.code, 'body': err.read().decode('utf-8', 'replace')}


def login():
    admin_file = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
                              'admin.txt')
    password = None
    for line in io.open(admin_file, encoding='utf-8'):
        if line.startswith('пароль:'):
            password = line.split(':', 1)[1].strip()
    signed = call('POST', '/api/auth/login', {'login': 'admin', 'password': password or ''})
    return signed.get('token')


def measure(seed, account_token, out):
    game = call('POST', '/api/games', {'name': 'Замер совета', 'playerName': 'Наблюдатель',
                                       'galaxySize': 'SMALL', 'observer': True, 'seed': seed,
                                       'totalPlayers': 3, 'galacticEvents': False},
                account_token)
    gid = (game.get('game') or {}).get('id')
    tok = (game.get('credentials') or {}).get('accessToken')
    if not gid:
        out.append((seed, None, 'партия не завелась: ' + str(game)[:120]))
        return
    try:
        call('POST', f'/api/games/{gid}/start', {'accessToken': tok}, account_token)
        call('POST', f'/api/games/{gid}/turn/advance', {'accessToken': tok, 'turns': 52},
             account_token)
        elected_turn = None
        session = {}
        began = time.time()
        for _ in range(16):
            session = call('GET', f'/api/games/{gid}/council?accessToken={tok}', None,
                           account_token)
            if isinstance(session, dict) and session.get('electedPlayerId'):
                elected_turn = session.get('turn')
                break
            call('POST', f'/api/games/{gid}/turn/advance', {'accessToken': tok, 'turns': 25},
                 account_token)
        out.append((seed, elected_turn,
                    '%.1f мин, голосов %s, нужно %s' % ((time.time() - began) / 60,
                                                        session.get('totalVotes'),
                                                        session.get('requiredVotes'))))
    finally:
        call('DELETE', f'/api/games/{gid}?accessToken={tok}', None, account_token)


if __name__ == '__main__':
    seeds = [int(a) for a in sys.argv[1:]] or [909101, 909102, 909103]
    token = login()
    if not token:
        print('вход администратором не удался')
        sys.exit(1)
    results = []
    threads = [threading.Thread(target=measure, args=(s, token, results)) for s in seeds]
    for t in threads:
        t.start()
    for t in threads:
        t.join()
    for seed, elected, note in sorted(results):
        verdict = ('ИЗБРАН на %s-м ходу' % elected) if elected else 'не избран за 425 ходов'
        print('seed %d: %s (%s)' % (seed, verdict, note))
