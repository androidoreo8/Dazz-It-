"""Run behind an HTTPS reverse proxy with access logs disabled for these routes."""
import json
import os
import re
from urllib.parse import parse_qs, urlencode
from urllib.request import Request, urlopen

CLIENT = os.environ["GOOGLE_CLIENT_ID"]
SECRET = os.environ["GOOGLE_CLIENT_SECRET"]
CALLBACK = os.environ["DAZZIT_AUTH_ORIGIN"] + "/callback"
SCOPE = "https://www.googleapis.com/auth/youtube.readonly"


def application(env, respond):
    headers = [("Cache-Control", "no-store"), ("Referrer-Policy", "no-referrer")]

    def redirect(url, args):
        respond("302 Found", headers + [("Location", url + "?" + urlencode(args))])
        return [b""]

    route = env["REQUEST_METHOD"], env["PATH_INFO"]
    try:
        params = parse_qs(env["QUERY_STRING"], max_num_fields=20)
        if route in (("GET", "/start"), ("GET", "/callback")):
            state = params["state"][0]
            if not re.fullmatch(r"[\w-]{43}", state, re.ASCII):
                raise ValueError()
            if route[1] == "/start":
                challenge = params["challenge"][0]
                if not re.fullmatch(r"[\w-]{43}", challenge, re.ASCII):
                    raise ValueError()
                return redirect("https://accounts.google.com/o/oauth2/v2/auth", dict(
                    client_id=CLIENT, redirect_uri=CALLBACK, response_type="code",
                    scope=SCOPE, state=state, code_challenge=challenge,
                    code_challenge_method="S256", prompt="select_account"))
            return redirect("dazzit-music://oauth/return", dict(
                state=state, code=params.get("code", [""])[0]))

        if route == ("POST", "/exchange") and 0 < int(env["CONTENT_LENGTH"]) <= 4096:
            data = json.loads(env["wsgi.input"].read(int(env["CONTENT_LENGTH"])))
            verifier = data["verifier"]
            if not re.fullmatch(r"[\w-]{43}", verifier, re.ASCII):
                raise ValueError()
            body = urlencode(dict(client_id=CLIENT, client_secret=SECRET,
                redirect_uri=CALLBACK, grant_type="authorization_code",
                code=data["code"], code_verifier=verifier)).encode()
            with urlopen(Request("https://oauth2.googleapis.com/token", data=body), timeout=10) as res:
                token = json.load(res)
            if SCOPE in token["scope"].split():
                result = json.dumps({"access_token": token["access_token"]}).encode()
                respond("200 OK", headers + [("Content-Type", "application/json")])
                return [result]
    except (KeyError, ValueError, TypeError, OSError):
        pass
    respond("400 Bad Request", headers)
    return [b""]
