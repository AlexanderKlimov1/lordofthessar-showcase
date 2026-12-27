# -*- coding: utf-8 -*-
"""Живая проверка лобби и налога (20.12.2026) — руками, против localhost:8080.

Лобби: голый вход (до выбора), готовность хоста, ворота старта, «ещё время», выбор в лобби,
удаление молчащего. Налог: ступени, отказ вне ступеней, доля в казну концом хода.
Запуск: python -I tools/lobby_smoke.py
"""
import io
import json
import urllib.request

BASE = 'http://localhost:8080'


def call(method, path, body=None, headers=None):
    data = json.dumps(body).encode('utf-8') if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, method=method,
                                 headers={'Content-Type': 'application/json', **(headers or {})})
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


def self_by(players, pid):
    return [x for x in players if x['id'] == pid][0]


acc = login()
ok = fail = 0


def check(name, cond, detail=''):
    global ok, fail
    print(('OK   ' if cond else 'ПРОВАЛ ') + name + ('' if cond else ' — ' + str(detail)[:160]))
    ok, fail = ok + (1 if cond else 0), fail + (0 if cond else 1)


game = call('POST', '/api/games', {'name': 'Дым лобби', 'playerName': 'Хозяин',
                                   'galaxySize': 'SMALL', 'totalPlayers': 4,
                                   'galacticEvents': False}, acc)
gid = game['game']['id']
host_tok = game['credentials']['accessToken']
host_pid = game['credentials']['playerId']
check('создатель готов с создания', game['players'][0]['lobbyReady'] is True)

bare = call('POST', f'/api/games/{gid}/join', {}, acc)
bare_pid = bare['credentials']['playerId']
bare_tok = bare['credentials']['accessToken']
check('голый вход: сразу в лобби, имя от записи, выбирает',
      bare_pid and self_by(bare['players'], bare_pid)['name']
      and not self_by(bare['players'], bare_pid)['lobbyReady'])

early = call('POST', f'/api/games/{gid}/start', {'accessToken': host_tok})
check('старт заперт, пока выбирают', early.get('ERROR') == 409,
      early.get('body', {}).get('message'))

no_kick = call('POST', f'/api/games/{gid}/lobby/{bare_pid}/kick', {}, {'X-Access-Token': host_tok})
check('живого не удаляют', no_kick.get('ERROR') == 409, no_kick.get('body', {}).get('message'))

extend = call('POST', f'/api/games/{gid}/lobby/extend', {}, {'X-Access-Token': bare_tok})
check('«ещё время» доступно и без вопроса', extend.get('ERROR') is None,
      extend.get('body', {}).get('message'))

chosen = call('POST', f'/api/games/{gid}/lobby/setup',
              {'playerName': 'Избранник', 'homeStarName': 'Избранная',
               'raceCode': 'SAKKRA', 'banner': 'PURPLE'},
              {**acc, 'X-Access-Token': bare_tok})
self = self_by(chosen['players'], bare_pid)
check('выбор в лобби делает готовым', self['lobbyReady'] is True and self['raceCode'] == 'SAKKRA')

started = call('POST', f'/api/games/{gid}/start', {'accessToken': host_tok})
check('все готовы — старт открыт', started.get('ERROR') is None
      and started['game']['status'] == 'IN_PROGRESS')

# Налог: на стартовавшей партии.
bad = call('POST', f'/api/games/{gid}/tax', {'accessToken': host_tok, 'rate': 55})
check('свыше половины не принимают', bad.get('ERROR') == 409, bad.get('body', {}).get('message'))
odd = call('POST', f'/api/games/{gid}/tax', {'accessToken': host_tok, 'rate': 15})
check('мимо ступеней не принимают', odd.get('ERROR') == 409, odd.get('body', {}).get('message'))
rate = call('POST', f'/api/games/{gid}/tax', {'accessToken': host_tok, 'rate': 50})
check('ставка 50% ставится', self_by(rate['players'], host_pid).get('taxRate') == 50)

home = [p for st in call('GET', f'/api/games/{gid}/map?accessToken={host_tok}')['systems']
        for p in st.get('planets') or [] if p.get('colony')][0]
made = home['colony']['production']
before = self_by(call('GET', f'/api/games/{gid}')['players'], host_pid)['credits']
# Ход считается, когда закончили ВСЕ люди: в партии их двое.
call('POST', f'/api/games/{gid}/turn/end', {'accessToken': host_tok})
call('POST', f'/api/games/{gid}/turn/end', {'accessToken': bare_tok})
after = self_by(call('GET', f'/api/games/{gid}')['players'], host_pid)['credits']
expected = home['colony']['income'] + made * 50 // 100
check('налог забрал долю производства в казну', after - before == expected,
      f"+{after - before}, ждали {expected} (доход {home['colony']['income']} + налог {made * 50 // 100})")

call('DELETE', f'/api/games/{gid}?accessToken={host_tok}')
print(f'проверок {ok + fail}, провалов {fail}')
