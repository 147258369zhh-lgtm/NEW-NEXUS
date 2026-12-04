import unittest
import json
from http.client import HTTPConnection
from http.server import ThreadingHTTPServer
from threading import Thread
import tempfile
from pathlib import Path
from urllib.parse import parse_qs, urlsplit
from relay import Relay, digest, handler, SCOPES


class TestRelay(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.calls = []
        self.clock = 5000
        self.accept_catalog = True
        self.relay = Relay(Path(self.tmp.name)/'private.db', 'app_example', 'test-secret',
                           'https://relay.example/oauth/callback', self.upstream, lambda: self.clock)
        self.verifier = 'a' * 43

    def upstream(self, path, **kw):
        self.calls.append((path, kw))
        if path == '/openapi/v2/token':
            return dict(access_token='provider-access', refresh_token='provider-refresh', expires_in=60,
                        token_type='Bearer', scope=SCOPES)
        if not self.accept_catalog:
            raise ValueError('unauthorized')
        return {'tasks': []}

    def attempt(self):
        attempt = self.relay.begin(digest(self.verifier))
        query = parse_qs(urlsplit(attempt['authorization_url']).query)
        self.assertNotIn('test-secret', attempt['authorization_url'])
        self.assertEqual(query['scope'], [SCOPES])
        return attempt['request_id'], {'state': query['state'], 'code':['test-code']}

    def test_verified_callback_and_one_time_collection(self):
        rid, callback = self.attempt()
        self.assertEqual(self.relay.collect(rid, self.verifier), {'status':'pending'})
        with self.assertRaises(ValueError):
            self.relay.collect(rid, 'b'*43)
        self.assertTrue(self.relay.callback(callback))
        self.assertFalse(self.relay.callback(callback))
        self.assertEqual(len(self.calls), 2)
        self.assertEqual(self.calls[0][1]['form']['client_secret'], 'test-secret')
        self.assertEqual(self.calls[1][1]['token'], 'provider-access')
        response = self.relay.collect(rid, self.verifier)
        self.assertNotIn('provider-', str(response))
        with self.assertRaises(ValueError):
            self.relay.collect(rid, self.verifier)
        self.clock += 45
        self.assertEqual(self.relay.access(response['session']), 'provider-access')
        self.assertEqual(self.calls[-1][1]['form']['grant_type'], 'refresh_token')
        self.relay.disconnect(response['session'])
        with self.assertRaises(PermissionError):
            self.relay.access(response['session'])

    def test_refresh_rotation_survives_reopen_and_omitted_fields(self):
        rid, callback = self.attempt()
        self.assertTrue(self.relay.callback(callback))
        session = self.relay.collect(rid, self.verifier)['session']
        seen = []
        def renew(path, *, form):
            self.assertEqual('/openapi/v2/token', path)
            seen.append(form['refresh_token'])
            result = dict(access_token=f'access-{len(seen)}', expires_in=60, token_type='Bearer')
            if len(seen) == 2:
                result.update(refresh_token='rotated', scope=SCOPES)
            return result
        for index in range(1, 5):
            self.clock += 45
            reopened = Relay(self.relay.database, 'app_example', 'test-secret', self.relay.redirect, renew, lambda: self.clock)
            self.assertEqual(f'access-{index}', reopened.access(session))
        self.assertEqual(['provider-refresh', 'provider-refresh', 'rotated', 'rotated'], seen)

    def test_explicitly_reduced_scope_or_invalid_rotation_does_not_commit(self):
        rid, callback = self.attempt()
        self.assertTrue(self.relay.callback(callback))
        session = self.relay.collect(rid, self.verifier)['session']
        self.clock += 45
        for overrides in ({'scope':'user.task.readable'}, {'scope':None}, {'refresh_token':''}, {'refresh_token':None}):
            with self.subTest(fields=list(overrides)):
                self.relay.upstream = lambda path, **kw: dict(self.upstream(path, **kw), **overrides)
                with self.assertRaises(ValueError):
                    self.relay.access(session)
                self.assertEqual('provider-refresh', self.calls[-1][1]['form']['refresh_token'])
        self.relay.upstream = self.upstream
        self.assertEqual('provider-access', self.relay.access(session))

    def test_wrong_state_expired_or_ambiguous_callback_never_exchanges(self):
        rid, callback = self.attempt()
        self.assertFalse(self.relay.callback(dict(callback, state=['b'*43])))
        self.assertFalse(self.relay.callback(dict(callback, code=['first','second'])))
        self.clock += 301
        self.assertFalse(self.relay.callback(callback))
        with self.assertRaises(ValueError):
            self.relay.collect(rid, self.verifier)
        self.assertFalse(self.calls)

    def test_failed_read_does_not_issue_session(self):
        rid, callback = self.attempt()
        self.accept_catalog = False
        self.assertFalse(self.relay.callback(callback))
        self.assertEqual(self.relay.collect(rid, self.verifier), {'status':'failed'})

    def test_task_wire_shape_does_not_return_sandbox_token_or_links(self):
        self.assertEqual(Relay.task(dict(task_id='12', status='working', name='sample', token='secret', link='other')),
                         {'id':'12','status':'working','name':'sample'})
        with self.assertRaises(ValueError):
            Relay.task({'task_id':'../bad','status':'working'})

    def test_invalid_task_catalog_does_not_confirm_authorization(self):
        for invalid in ({'error':'denied'}, {'tasks':{}}, {'tasks':'unexpected'}, {'tasks':[{}]}):
            with self.subTest(invalid=invalid):
                self.relay.upstream = lambda path, **kw: self.upstream(path, **kw) if path.endswith('/token') else invalid
                rid, callback = self.attempt()
                self.assertFalse(self.relay.callback(callback))
                self.assertEqual({'status':'failed'}, self.relay.collect(rid, self.verifier))

    def test_http_authorize_submit_read_refresh_and_disconnect(self):
        tasks = []
        def upstream(path, **kw):
            if path.endswith('/token'):
                return self.upstream(path, **kw)
            self.assertEqual('provider-access', kw['token'])
            if path == '/openapi/v2/tasks':
                self.assertEqual({'prompt':'fixture'}, kw['body'])
                tasks.append({'task_id':'12', 'status':'working', 'name':'fixture', 'private':'filtered'})
                return tasks[0]
            self.assertIn(path, ['/openapi/v2/tasks?page=1&size=1','/openapi/v2/tasks?page=1&size=10'])
            return {'tasks':tasks}
        self.relay.upstream = upstream
        server = ThreadingHTTPServer(('127.0.0.1', 0), handler(self.relay))
        worker = Thread(target=server.serve_forever, daemon=True)
        worker.start()
        def request(method, path, body=None, session=None):
            connection = HTTPConnection(*server.server_address, timeout=3)
            try:
                headers = {'Authorization':'Bearer '+session} if session else {}
                connection.request(method, path, json.dumps(body) if body is not None else None, headers)
                response = connection.getresponse()
                payload = response.read()
                return response.status, json.loads(payload) if response.headers.get_content_type() == 'application/json' else None
            finally:
                connection.close()
        try:
            code, attempt = request('POST', '/v1/begin', {'proof':digest(self.verifier)})
            self.assertEqual(200, code)
            state = parse_qs(urlsplit(attempt['authorization_url']).query)['state'][0]
            self.assertEqual(200, request('GET', '/oauth/callback?code=fixture&state='+state)[0])
            code, ready = request('POST', '/v1/collect', {'request_id':attempt['request_id'], 'verifier':self.verifier})
            self.assertEqual((200, 'ready'), (code, ready['status']))
            session = ready['session']
            self.assertEqual((200, {'tasks':[]}), request('GET', '/v1/tasks', session=session))
            code, task = request('POST', '/v1/tasks', {'prompt':'fixture'}, session)
            self.assertEqual((201, {'id':'12', 'status':'working', 'name':'fixture'}), (code, task))
            tasks[0]['status'] = 'completed'
            self.clock += 45
            code, refreshed = request('GET', '/v1/tasks', session=session)
            self.assertEqual((200, [dict(task, status='completed')]), (code, refreshed['tasks']))
            self.assertEqual(['authorization_code', 'refresh_token'], [kw['form']['grant_type'] for _, kw in self.calls])
            self.assertEqual(200, request('POST', '/v1/disconnect', {}, session)[0])
            self.assertEqual(401, request('GET', '/v1/tasks', session=session)[0])
            self.assertEqual(1, len(tasks))
        finally:
            server.shutdown()
            worker.join()
            server.server_close()


if __name__ == '__main__':
    unittest.main()
