"""Nexo WorkBuddy OAuth relay. Deploy a single instance behind an HTTPS reverse proxy."""
from contextlib import closing, contextmanager
import hashlib
import hmac
import json
import os
import re
import secrets
import sqlite3
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.error import HTTPError, URLError
from urllib.parse import parse_qs, urlencode, urlsplit
from urllib.request import HTTPRedirectHandler, Request, build_opener

ORIGIN = 'https://www.workbuddy.cn'
SCOPES = 'user.task.readable user.task.invokable'
MAX = 32768
AUTH_TTL = 300
SESSION_TTL = 30 * 86400
TOKEN_PATTERN = re.compile(r'[A-Za-z0-9_-]{43}')


def digest(text):
    return hashlib.sha256(text.encode('ascii')).hexdigest()


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


def provider(path, *, form=None, body=None, token=None):
    headers = {'Accept': 'application/json'}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    payload = None
    if form is not None:
        headers['Content-Type'] = 'application/x-www-form-urlencoded'
        payload = urlencode(form).encode()
    elif body is not None:
        headers['Content-Type'] = 'application/json'
        payload = json.dumps(body, ensure_ascii=False).encode()
    req = Request(ORIGIN + path, data=payload, headers=headers)
    with build_opener(NoRedirect).open(req, timeout=12) as response:
        result = response.read(MAX + 1)
        if len(result) > MAX:
            raise ValueError('oversized response')
        decoded = json.loads(result)
        if not isinstance(decoded, dict):
            raise ValueError('invalid response')
        return decoded


class Relay:
    def __init__(self, database, client_id, client_secret, redirect, upstream=provider, now=time.time):
        parsed = urlsplit(redirect)
        if (parsed.scheme != 'https' or not parsed.hostname or parsed.username or parsed.password or
                parsed.path != '/oauth/callback' or parsed.query or parsed.fragment or not client_id or not client_secret):
            raise ValueError('configure HTTPS public callback, app id and secret')
        self.database, self.client_id, self.secret = database, client_id, client_secret
        self.redirect, self.upstream, self.now = redirect, upstream, now
        with self.db() as db:
            db.executescript('''CREATE TABLE IF NOT EXISTS auth (rid TEXT PRIMARY KEY, proof TEXT NOT NULL,
                state TEXT UNIQUE NOT NULL, expires INTEGER NOT NULL, status TEXT NOT NULL, grant TEXT);
                CREATE TABLE IF NOT EXISTS sessions (token TEXT PRIMARY KEY, expires INTEGER NOT NULL,
                grant TEXT NOT NULL);''')

    @contextmanager
    def db(self):
        with closing(sqlite3.connect(self.database, timeout=20, isolation_level='IMMEDIATE')) as db, db:
            yield db

    def begin(self, proof):
        if not isinstance(proof, str) or not re.fullmatch(r'[0-9a-f]{64}', proof):
            raise ValueError('invalid proof')
        rid, state = secrets.token_urlsafe(32), secrets.token_urlsafe(32)
        with self.db() as db:
            db.execute('DELETE FROM auth WHERE expires <= ?', (self.now(),))
            db.execute('DELETE FROM sessions WHERE expires <= ?', (self.now(),))
            if db.execute('SELECT count(*) FROM auth').fetchone()[0] >= 128:
                raise ValueError('capacity')
            db.execute('INSERT INTO auth VALUES (?,?,?,?,?,NULL)', (rid, proof, digest(state), int(self.now())+AUTH_TTL, 'pending'))
        return {'request_id': rid, 'authorization_url': ORIGIN + '/openapi/v2/authorize?' + urlencode(dict(
            response_type='code', client_id=self.client_id, redirect_uri=self.redirect, scope=SCOPES, state=state))}

    def exchange(self, form):
        row = self.upstream('/openapi/v2/token', form=dict(form, client_id=self.client_id, client_secret=self.secret))
        access, expiry = row.get('access_token'), row.get('expires_in')
        # A refresh need not rotate its token or repeat the previously authorized scope.
        refreshing = form.get('grant_type') == 'refresh_token'
        refresh = row.get('refresh_token', form.get('refresh_token') if refreshing else None)
        scope = row.get('scope', SCOPES if refreshing else None)
        if not isinstance(access, str) or not 0 < len(access) <= 8192 or not access.isascii() or not access.isprintable() or ' ' in access or row.get('token_type','').lower() != 'bearer':
            raise ValueError('invalid access token')
        if type(expiry) is not int or not 1 <= expiry <= 86400 * 7 or not isinstance(scope, str) or not set(SCOPES.split()).issubset(scope.split()):
            raise ValueError('invalid grant')
        if ('refresh_token' in row or refresh is not None) and (not isinstance(refresh, str) or not 0 < len(refresh) <= 8192 or not refresh.isascii() or not refresh.isprintable()):
            raise ValueError('invalid refresh token')
        return {'access': access, 'refresh': refresh, 'expires': int(self.now()) + expiry}

    def callback(self, params):
        def single(key):
            entries = params.get(key, [])
            return entries[0] if len(entries) == 1 else ''
        state, code, error = single('state'), single('code'), single('error')
        if not TOKEN_PATTERN.fullmatch(state) or bool(code) == bool(error) or len(code) > 4096:
            return False
        hashed = digest(state)
        with self.db() as db:
            updated = db.execute("UPDATE auth SET status='exchanging' WHERE state=? AND status='pending' AND expires>?",
                                 (hashed, self.now())).rowcount
        if updated != 1:
            return False
        try:
            if error:
                raise ValueError('denied')
            grant = self.exchange({'grant_type':'authorization_code', 'code':code, 'redirect_uri':self.redirect})
            self.list_tasks(grant['access'], 1)
            with self.db() as db:
                return db.execute("UPDATE auth SET status='ready',grant=? WHERE state=? AND expires>?",
                                  (json.dumps(grant), hashed, self.now())).rowcount == 1
        except (ValueError, OSError, TypeError, AttributeError):
            with self.db() as db:
                db.execute("UPDATE auth SET status='failed' WHERE state=?", (hashed,))
            return False

    def collect(self, rid, verifier):
        if not all(isinstance(x, str) and TOKEN_PATTERN.fullmatch(x) for x in (rid, verifier)):
            raise ValueError('invalid request')
        with self.db() as db:
            db.execute('BEGIN IMMEDIATE')
            row = db.execute('SELECT proof,status,grant FROM auth WHERE rid=? AND expires>?', (rid,self.now())).fetchone()
            if not row or not hmac.compare_digest(row[0], digest(verifier)):
                raise ValueError('unknown request')
            if row[1] != 'ready':
                return {'status':row[1]}
            session = secrets.token_urlsafe(32)
            db.execute('INSERT INTO sessions VALUES (?,?,?)', (digest(session),int(self.now())+SESSION_TTL,row[2]))
            db.execute('DELETE FROM auth WHERE rid=?',(rid,))
            return {'status':'ready','session':session}

    def access(self, session):
        if not TOKEN_PATTERN.fullmatch(session):
            raise PermissionError()
        key = digest(session)
        with self.db() as db:
            db.execute('BEGIN IMMEDIATE')
            row = db.execute('SELECT grant FROM sessions WHERE token=? AND expires>?',(key,self.now())).fetchone()
            if not row:
                raise PermissionError()
            grant = json.loads(row[0])
            if self.now() >= grant['expires'] - 30:
                if not grant['refresh']:
                    raise PermissionError()
                grant = self.exchange({'grant_type':'refresh_token','refresh_token':grant['refresh']})
                db.execute('UPDATE sessions SET grant=? WHERE token=?',(json.dumps(grant),key))
            return grant['access']

    def disconnect(self, session):
        if TOKEN_PATTERN.fullmatch(session):
            with self.db() as db:
                db.execute('DELETE FROM sessions WHERE token=?',(digest(session),))

    @staticmethod
    def task(row):
        tid, status, name = row.get('task_id'), row.get('status'), row.get('name', '')
        if not isinstance(tid, str) or not re.fullmatch(r'[0-9]{1,32}', tid) or not isinstance(status, str) or not isinstance(name, str):
            raise ValueError('invalid task')
        return {'id':tid, 'status':status[:40], 'name':name[:120]}

    def list_tasks(self, access_token, size):
        result = self.upstream(f'/openapi/v2/tasks?page=1&size={size}', token=access_token)
        tasks = result.get('tasks')
        if not isinstance(tasks, list):
            raise ValueError('invalid task list')
        return [self.task(item) for item in tasks[:size]]


def handler(relay):
    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *_):
            pass  # Paths/queries/bodies can contain an OAuth code or task text.

        def reply(self, status, result, html=False):
            data = (result if html else json.dumps(result, ensure_ascii=False)).encode()
            self.send_response(status)
            self.send_header('Cache-Control', 'no-store')
            self.send_header('Content-Security-Policy', "default-src 'none'; frame-ancestors 'none'")
            self.send_header('Referrer-Policy', 'no-referrer')
            self.send_header('Content-Type', ('text/html' if html else 'application/json')+'; charset=utf-8')
            self.send_header('Content-Length', str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def do_GET(self):
            self.dispatch()

        def do_POST(self):
            self.dispatch()

        def dispatch(self):
            url = urlsplit(self.path)
            try:
                if self.command == 'GET' and url.path == '/oauth/callback':
                    success = len(url.query) <= 8192 and relay.callback(parse_qs(url.query, max_num_fields=16))
                    text = '授权完成，请返回 Nexo。' if success else '授权未完成，请返回 Nexo 重试。'
                    return self.reply(200 if success else 400, '<meta charset=utf-8><p>'+text+'</p>', True)
                if url.query:
                    return self.reply(400, {'error':'INVALID_REQUEST'})
                data = {}
                if self.command == 'POST':
                    size = int(self.headers.get('Content-Length', '0'))
                    if not 1 <= size <= MAX:
                        raise ValueError('invalid size')
                    data = json.loads(self.rfile.read(size))
                    if not isinstance(data, dict):
                        raise ValueError('invalid body')
                if self.command == 'POST' and url.path == '/v1/begin':
                    return self.reply(200, relay.begin(data.get('proof')))
                if self.command == 'POST' and url.path == '/v1/collect':
                    return self.reply(200, relay.collect(data.get('request_id'), data.get('verifier')))
                session = self.headers.get('Authorization', '').removeprefix('Bearer ')
                if self.command == 'POST' and url.path == '/v1/disconnect':
                    relay.disconnect(session)
                    return self.reply(200, {'ok':True})
                if url.path == '/v1/tasks':
                    token = relay.access(session)
                    if self.command == 'GET':
                        return self.reply(200, {'tasks': relay.list_tasks(token, 10)})
                    task = data.get('prompt')
                    if not isinstance(task, str) or not 1 <= len(task.strip()) <= 2000:
                        raise ValueError('invalid prompt')
                    result = relay.upstream('/openapi/v2/tasks', body={'prompt':task.strip()}, token=token)
                    return self.reply(201, relay.task(result))
                return self.reply(404, {'error':'NOT_FOUND'})
            except PermissionError:
                self.reply(401, {'error':'REAUTH_REQUIRED'})
            except (HTTPError, URLError, TimeoutError):
                self.reply(502, {'error':'UPSTREAM_UNAVAILABLE'})
            except (ValueError, TypeError, KeyError, AttributeError, sqlite3.Error):
                self.reply(400, {'error':'REQUEST_FAILED'})
    return Handler


if __name__ == '__main__':
    os.umask(0o077)
    relay = Relay(os.environ['WB_DB'], os.environ['WB_CLIENT_ID'], os.environ['WB_CLIENT_SECRET'], os.environ['WB_REDIRECT_URI'])
    class LocalServer(ThreadingHTTPServer):
        def get_request(self):
            sock, addr = super().get_request()
            sock.settimeout(25)
            return sock, addr
    LocalServer(('127.0.0.1', int(os.environ.get('WB_PORT', '8764'))), handler(relay)).serve_forever()
