"""Run only on a disposable loopback Compose verification stack. Creates test data."""

import argparse
import concurrent.futures
import http.cookiejar
import os
import re
import ssl
import statistics
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from collections import Counter
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--project', required=True, help='An isolated gate-ci or gate-final-local Compose project.')
args = parser.parse_args()
if not re.fullmatch(r'gate-ci(?:-[a-z0-9]+)*|gate-final-local', args.project):
    parser.error('Use a reserved validation project name.')
BASE = os.environ.get('GATE_VERIFY_URL', 'https://localhost:18443')
url = urllib.parse.urlsplit(BASE)
if url.scheme != 'https' or url.hostname != 'localhost' or url.path or url.port is None:
    parser.error('Use a supported local HTTPS verification URL.')
CONTAINER = f'{args.project}-postgres-1'
proxy = f'{args.project}-proxy-1'
config_files = subprocess.check_output(['docker','inspect','--format',
    '{{ index .Config.Labels "com.docker.compose.project.config_files" }}', CONTAINER], text=True)
if 'compose.verify.yml' not in config_files:
    parser.error('Target must use the loopback verification Compose override.')
published = subprocess.check_output(['docker','port',proxy,'443/tcp'],text=True)
if not published.strip() or any(line not in (f'127.0.0.1:{url.port}', f'[::1]:{url.port}')
                               for line in published.splitlines()):
    parser.error('The HTTPS port must match the loopback-only verification proxy.')
state = Path(os.environ.get('GATE_VERIFY_STATE', Path(__file__).resolve().parents[1] / 'backups/predeploy'))
CTX = ssl.create_default_context(cafile=state / 'caddy-root.crt')
users = 25
run_id = uuid.uuid4().hex
password = uuid.uuid4().hex
seed = f'{run_id}-seed@example.invalid'

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None

def request(client, path, payload=None):
    data = urllib.parse.urlencode(payload, doseq=True).encode() if payload is not None else None
    try:
        with client.open(BASE + path, data=data, timeout=25) as r:
            return r.status, r.getheader('Location'), r.read().decode()
    except urllib.error.HTTPError as r:
        with r:
            return r.code, r.headers.get('Location'), r.read().decode()

def client():
    return urllib.request.build_opener(
        NoRedirect(), urllib.request.HTTPSHandler(context=CTX),
        urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))

def csrf(html):
    return re.search(r'name="_csrf"[^>]*value="([^"]+)"', html)[1]

def sql(query):
    cmd = ['docker','exec','-i',CONTAINER,'psql','-v','ON_ERROR_STOP=1','-U','gate','-d','gate','-qAt']
    return subprocess.run(cmd,input=query,text=True,capture_output=True,check=True).stdout.strip()

probe = client()
assert request(probe, '/actuator/health')[0] == 200
_, _, form = request(probe, '/signup')
assert request(probe, '/signup', {'email':seed,'password':password,'_csrf':csrf(form)})[0] == 302
sql(f"""INSERT INTO users(email,password_hash)
SELECT '{run_id}-' || n || '@example.invalid', u.password_hash
FROM users u CROSS JOIN generate_series(0,24) n WHERE u.email='{seed}';""")
slot = sql(f"""INSERT INTO slot (capacity,remaining,name,starts_at)
VALUES (100,100,'gate-http-load-{run_id}',clock_timestamp() + interval '2 days')
RETURNING id;""")
assert slot.isdigit()
seat_path = f'/slots/{slot}/seats'
code, _, seat_html = request(probe, seat_path)
assert code == 200
seat_ids = re.findall(r'<input[^>]*name="seatIds"[^>]*value="(\d+)"',seat_html)
assert len(seat_ids) == len(set(seat_ids)) == 100

def login(index):
    c=client()
    _, _, form = request(c, '/login')
    status, dest, _ = request(c, '/login', {
        'email':f'{run_id}-{index}@example.invalid','password':password,'_csrf':csrf(form)})
    assert status == 302 and dest and urllib.parse.urlsplit(dest).path == '/slots', 'Login failed. Use a fresh verification stack so its IP login allowance is available.'
    code, _, page = request(c, seat_path)
    assert code == 200
    return c, csrf(page)

def submit(session, ids):
    c, token = session
    begin=time.perf_counter()
    try:
        status, dest, html = request(c,'/payment',{'slotId':slot,'seatIds':ids,'_csrf':token})
        target = urllib.parse.urlsplit(dest).path if dest else None
        if status == 200 and 'id="pay-button"' in html: result='accepted'
        elif status == 302 and target == seat_path: result='conflict'
        else: result=f'unexpected_http_{status}'
    except (TimeoutError, urllib.error.URLError) as error:
        result=type(error).__name__
    return result, (time.perf_counter()-begin)*1000

with concurrent.futures.ThreadPoolExecutor(max_workers=25) as pool:
    sessions = list(pool.map(login,range(users)))
    groups = [seat_ids[i:i+4] for i in range(0,100,4)]
    wave1 = [pool.submit(submit,sessions[i],groups[i]) for i in range(users)]
    outcomes = [f.result() for f in wave1]
    assert Counter(r for r,_ in outcomes) == {'accepted':25}, Counter(r for r,_ in outcomes)
    # All 100 seats are held. Each account now attempts seats held by another account.
    wave2 = [pool.submit(submit,sessions[i],groups[(i+1)%users]) for _ in range(7) for i in range(users)]
    outcomes.extend(f.result() for f in wave2)

result=Counter(r for r,_ in outcomes)
values=sorted(ms for _,ms in outcomes)
print(f'HTTP checkout 200 requests, max concurrency 25: {dict(result)}; median {statistics.median(values):.0f}ms; p95 {values[(len(values)*95+99)//100-1]:.0f}ms')
assert result == {'accepted':25,'conflict':175}, result
state=sql(f"""SELECT s.remaining, count(r.id), count(distinct r.seat_id),count(distinct r.user_id)
FROM slot s LEFT JOIN reservation r ON r.slot_id=s.id AND r.status='HELD'
WHERE s.id={slot} GROUP BY s.remaining;""")
print('DB remaining|holds|distinct seats|accounts:', state)
assert state == '0|100|100|25', state
assert request(probe,'/actuator/health')[0] == 200
print('PASS HTTP capacity, conflict responses and database integrity')
