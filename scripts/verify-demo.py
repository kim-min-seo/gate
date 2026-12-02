"""HTTPS smoke test using only Python's standard library and an explicit local CA.
Never confirms a payment. Run only against the isolated verification stack.
"""
import argparse
import http.cookiejar
import concurrent.futures
import pathlib
import os
import re
import ssl
import urllib.error
import urllib.parse
import urllib.request
import uuid
from datetime import date, timedelta

p = argparse.ArgumentParser()
p.add_argument('--after-restart', action='store_true')
args = p.parse_args()
root = pathlib.Path(__file__).resolve().parent.parent
state = pathlib.Path(os.environ.get('GATE_VERIFY_STATE', root / 'backups/predeploy'))
jar = http.cookiejar.MozillaCookieJar(str(state / 'cookies.txt'))
if args.after_restart:
    jar.load(ignore_discard=True)
context = ssl.create_default_context(cafile=str(state / 'caddy-root.crt'))
opener = urllib.request.build_opener(urllib.request.HTTPSHandler(context=context), urllib.request.HTTPCookieProcessor(jar))
base = os.environ.get('GATE_VERIFY_URL', 'https://localhost:18443')

def request(path, fields=None, client=opener):
    data = urllib.parse.urlencode(fields, doseq=True).encode() if fields is not None else None
    try:
        with client.open(base + path, data=data, timeout=30) as r:
            return r.status, r.read().decode(), r.geturl()
    except urllib.error.HTTPError as r:
        return r.code, r.read().decode(), r.geturl()

def csrf(html):
    return re.search(r'name="_csrf"[^>]*value="([^"]+)"', html)[1]

assert request('/actuator/health')[0] == 200
if args.after_restart:
    code, html, _ = request('/my-reservations')
    assert code == 200 and 'MY RESERVATIONS' in html, 'Login lost across container restart'
    print('PASS HTTPS and same authenticated session after application + Redis restart')
    raise SystemExit(0)

_, html, _ = request('/signup')
code, html, _ = request('/signup', {'email': f'https-check-{uuid.uuid4().hex}@example.invalid', 'password': uuid.uuid4().hex, '_csrf': csrf(html)})
assert code == 200 and any(c.name == 'GATE_SESSION' and c.secure and c.has_nonstandard_attr('HttpOnly') for c in jar), 'Secure session cookie missing'
print('PASS HTTPS certificate chain, signup and Secure/HttpOnly session cookie')
_, html, _ = request('/slots?date=' + (date.today() + timedelta(days=1)).isoformat())
seat_path = re.search(r'href="(/slots/(\d+)/seats)"', html)
assert seat_path, 'No future slots'
slot_id = seat_path[2]
_, html, _ = request(seat_path[1])
assert len(re.findall(r'name="seatIds"', html)) == 100
code, html, _ = request('/reservations/auto', {'slotId': slot_id, 'count': 4, '_csrf': csrf(html)})
assert code == 200 and 'id="pay-button"' in html and '40000' in html
_, html, _ = request(seat_path[1])
ids = [re.search(r'value="(\d+)"', tag)[1] for tag in re.findall(r'<input[^>]*name="seatIds"[^>]*>', html) if 'disabled' not in tag][:4]
code, html, _ = request('/payment', {'slotId': slot_id, 'seatIds': ids, '_csrf': csrf(html)})
assert code == 200 and 'id="pay-button"' in html
print('PASS 100-seat page, automatic 4-seat checkout and manual replacement')
_, html, _ = request('/my-reservations')
reservation_id = re.search(r'name="reservationId"[^>]*value="(\d+)"', html)[1]
code, html, _ = request('/reservations/cancel', {'reservationId': reservation_id, '_csrf': csrf(html)})
assert code == 200
_, html, _ = request('/my-reservations')
assert 'name="reservationId"' not in html, 'Order not fully released'
assert request('/reservations/cancel', {'reservationId': reservation_id})[0] == 403
assert request('/api/admin/summary')[0] == 403
assert request('/actuator/env')[0] == 404
print('PASS whole held-order cancellation, CSRF, admin access and private actuator endpoint')
def signed_in_client(redirect_handler=None):
    cookies = http.cookiejar.CookieJar()
    client = urllib.request.build_opener(
        urllib.request.HTTPSHandler(context=context),
        urllib.request.HTTPCookieProcessor(cookies))
    _, signup_html, _ = request('/signup', client=client)
    code, _, url = request('/signup', {
        'email': f'race-{uuid.uuid4().hex}@example.invalid',
        'password': uuid.uuid4().hex,
        '_csrf': csrf(signup_html)
    }, client)
    assert code == 200 and urllib.parse.urlsplit(url).path == '/slots'
    if redirect_handler is not None:
        return urllib.request.build_opener(urllib.request.HTTPSHandler(context=context),
                                           urllib.request.HTTPCookieProcessor(cookies), redirect_handler)
    return client

def attempt_seat(client):
    _, seats_html, _ = request(seat_path[1], client=client)
    code, result, url = request('/payment', {
        'slotId': slot_id, 'seatIds': ids[0], '_csrf': csrf(seats_html)
    }, client)
    assert code == 200
    if 'id="pay-button"' in result:
        return True
    assert urllib.parse.urlsplit(url).path == seat_path[1]
    return False

clients = [signed_in_client(), signed_in_client()]
with concurrent.futures.ThreadPoolExecutor(max_workers=2) as workers:
    assert sorted(workers.map(attempt_seat, clients)) == [False, True]
print('PASS two HTTP checkout requests for the same seat, one checkout accepted')

# Use a fresh account and check first-response status without following redirects.
class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None

limited_client = signed_in_client(NoRedirect())
_, seats_html, _ = request(seat_path[1], client=limited_client)
token = csrf(seats_html)
fields = {'slotId': slot_id, 'count': 0, '_csrf': token}
for attempt in range(12):
    status = request('/reservations/auto', fields, limited_client)[0]
    assert status == 302, f'Checkout attempt {attempt + 1}: expected 302, got {status}'
assert request('/payment', {'slotId': slot_id, 'seatIds': ids, '_csrf': token}, limited_client)[0] == 429
print('PASS shared checkout request limit')

jar.save(ignore_discard=True)
print('Session probe saved under ignored backups/. No payment approval was performed.')
