# -*- coding: utf-8 -*-
"""Живой дым реплея (21.12.2026) — руками, против localhost:8080: снапшок хода,
файл ZIP, импорт и подъём партии с хода, журнал в поднятой.
Запуск: python -I tools/replay_smoke.py
"""
import io
import json
import time
import urllib.request

BASE = 'http://localhost:8080'


def call(method, path, body=None, headers=None):
    data = json.dumps(body).encode('utf-8') if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, method=method,
                                 headers={'Content-Type': 'application/json',
                                          'Accept-Language': 'ru', **(headers or {})})
    try:
        with urllib.request.urlopen(req, timeout=60) as resp:
            text = resp.read().decode('utf-8')
            return json.loads(text) if text else None
    except urllib.error.HTTPError as err:
        return {'ERROR': err.code, 'body': json.loads(err.read().decode('utf-8', 'replace'))}


def login():
    password = None
    for line in io.open('admin.txt', encoding='utf-8'):
        if line.startswith('пароль:'):
            password = line.split(':', 1)[1].strip()
    return {'X-Account-Token': call('POST', '/api/auth/login',
                                    {'login': 'admin', 'password': password})['token']}


acc = login()
ok = fail = 0


def check(name, cond, detail=''):
    global ok, fail
    print(('OK   ' if cond else 'ПРОВАЛ ') + name + ('' if cond else ' — ' + str(detail)[:180]))
    ok, fail = ok + (1 if cond else 0), fail + (0 if cond else 1)


game = call('POST', '/api/games', {'name': 'Дым реплея', 'playerName': 'Хроникёр',
                                   'galaxySize': 'SMALL', 'totalPlayers': 2,
                                   'galacticEvents': False}, acc)
gid = game['game']['id']
tok = game['credentials']['accessToken']
call('POST', f'/api/games/{gid}/start', {'accessToken': tok})
call('POST', f'/api/games/{gid}/turn/end', {'accessToken': tok})

info = None
for _ in range(30):
    info = call('GET', f'/api/games/{gid}/replay?accessToken={tok}')
    if isinstance(info, dict) and info.get('available'):
        break
    time.sleep(1)
check('снапшок первого хода появился', info.get('turns') == [1], str(info)[:160])

req = urllib.request.Request(BASE + f'/api/games/{gid}/replay/file?accessToken={tok}',
                             headers={'Accept-Language': 'ru'})
with urllib.request.urlopen(req, timeout=60) as resp:
    replay_zip = resp.read()
check('файл реплея — ZIP', len(replay_zip) > 100 and replay_zip[:2] == b'PK',
      f'{len(replay_zip)} байт')

up = urllib.request.Request(BASE + '/api/replays/import', data=replay_zip, method='POST',
                            headers={'Content-Type': 'application/zip', 'Accept-Language': 'ru',
                                     **acc})
with urllib.request.urlopen(up, timeout=60) as resp:
    uploaded = json.loads(resp.read().decode('utf-8'))
check('импорт называет партию и ходы',
      uploaded.get('name') == 'Дым реплея' and uploaded.get('turns') == [1], str(uploaded)[:160])

risen = call('POST', f"/api/replays/{uploaded.get('id')}/load", {'turn': 1}, acc)
risen_game = ((risen or {}).get('game') or {})
check('партия поднялась с первого хода (ходит со второго)',
      risen_game.get('status') == 'IN_PROGRESS' and risen_game.get('turn') == 2,
      str(risen)[:200])

risen_tok = ((risen or {}).get('credentials') or {}).get('accessToken')
risen_log = call('GET', f"/api/games/{risen_game.get('id')}/log?page=0&accessToken={risen_tok}")
turns_of_log = [one.get('turn') for one in (risen_log or {}).get('turns') or []]
check('журнал поднялся вместе с партией', turns_of_log == [1], str(risen_log)[:200])

old_log = call('GET', f'/api/games/{gid}/log?page=0&accessToken={tok}')
check('у исходной партии журнал на месте',
      [one.get('turn') for one in (old_log or {}).get('turns') or []] == [1],
      str(old_log)[:160])

call('DELETE', f"/api/games/{risen_game.get('id')}/admin")
call('DELETE', f'/api/games/{gid}/admin')
print(f'проверок {ok + fail}, провалов {fail}')
