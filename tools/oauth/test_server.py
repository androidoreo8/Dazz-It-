import io
import json
import os
import unittest
from unittest.mock import patch
from urllib.parse import parse_qs, urlsplit

with patch.dict(os.environ, GOOGLE_CLIENT_ID="test", GOOGLE_CLIENT_SECRET="private",
                DAZZIT_AUTH_ORIGIN="https://auth.example.org"):
    import server


class BrowserLoginTest(unittest.TestCase):
    def request(self, route, query="", body=None):
        raw = json.dumps(body).encode() if body else b""
        env = dict(REQUEST_METHOD="POST" if body else "GET", PATH_INFO=route,
                   QUERY_STRING=query, CONTENT_LENGTH=str(len(raw)))
        env["wsgi.input"] = io.BytesIO(raw)
        result = []
        data = server.application(env, lambda status, headers: result.extend([status, dict(headers)]))
        self.assertEqual(result[1]["Cache-Control"], "no-store")
        return result[0], result[1].get("Location"), b"".join(data)

    def test_browser_round_trip(self):
        state = "x" * 43
        challenge = "y" * 43
        _, url, _ = self.request("/start", f"state={state}&challenge={challenge}")
        self.assertEqual(urlsplit(url).hostname, "accounts.google.com")
        fields = parse_qs(urlsplit(url).query)
        self.assertEqual(fields["code_challenge_method"], ["S256"])
        self.assertEqual(fields["code_challenge"], [challenge])
        self.assertEqual(fields["redirect_uri"], [server.CALLBACK])
        self.assertNotIn("private", url)
        _, link, _ = self.request("/callback", f"state={state}&code=a%2Fb")
        self.assertEqual(link, f"dazzit-music://oauth/return?state={state}&code=a%2Fb")

    def test_reject_invalid_requests(self):
        self.assertEqual(self.request("/callback", "state=bad&code=abc")[0], "400 Bad Request")
        self.assertEqual(self.request("/exchange", body={"verifier": "bad"})[0], "400 Bad Request")

    @patch.object(server, "urlopen")
    def test_only_access_token_returned(self, post):
        reply = dict(scope=server.SCOPE, access_token="access", refresh_token="private")
        post.return_value = io.BytesIO(json.dumps(reply).encode())
        verifier = "v" * 43
        _, _, result = self.request("/exchange", body=dict(verifier=verifier, code="abc"))
        self.assertEqual(json.loads(result), {"access_token": "access"})
        self.assertEqual(parse_qs(post.call_args.args[0].data.decode())["code_verifier"], [verifier])
