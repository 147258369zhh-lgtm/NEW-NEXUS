import unittest
import tempfile
from pathlib import Path
from urllib.parse import parse_qs, urlsplit
from relay import Relay, digest, SCOPES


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


if __name__ == '__main__':
    unittest.main()
