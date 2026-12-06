#!/usr/bin/env bash
# Dev only. Makes one demo login per role through the real API (Git Bash on Windows, or any bash).
#
#   bash infra/demo/activate-demo-users.sh            # API at http://localhost:8080
#   API_URL=http://127.0.0.1:8080 bash infra/demo/activate-demo-users.sh
#
# Asks for an IT_ADMINISTRATOR email and password and one demo password (same for all demo users).
# Nothing is stored, and no password or token is printed. Safe to run more than once.
# Refuses any API that is not on localhost.
#
# Per role it tries, in order:
#   1. the seeded user from seed-demo.sql (if there is one for the role)
#   2. a dedicated demo user, demo.<role>@demo.example.com
# A user counts as ready when it can sign in with the demo password. A missing user is invited
# (POST /api/admin/users) and activated (POST /api/auth/activate). Seeded users have no password
# and the API cannot give an existing user one, so on a fresh database the dedicated user is used.
set -euo pipefail

API_URL="${API_URL:-http://localhost:8080}"
API_URL="${API_URL%/}"

case "$API_URL" in
  http://localhost|http://localhost:*|http://127.0.0.1|http://127.0.0.1:*|http://\[::1\]|http://\[::1\]:*) ;;
  *) echo "Refusing to run: API_URL must be http://localhost, 127.0.0.1 or [::1] (got: $API_URL)" >&2; exit 1 ;;
esac

PYTHON=""
for candidate in python python3; do
  if command -v "$candidate" >/dev/null 2>&1 && "$candidate" -c 'import sys; sys.exit(sys.version_info < (3, 8))' 2>/dev/null; then
    PYTHON="$candidate"; break
  fi
done
[ -n "$PYTHON" ] || { echo "Python 3.8+ is needed (used for HTTP and JSON)." >&2; exit 1; }

read -rp  "Admin email: " ADMIN_EMAIL
read -rsp "Admin password: " ADMIN_PASSWORD; echo
read -rsp "Demo password for all demo users (12-128 characters): " DEMO_PASSWORD; echo
read -rsp "Repeat demo password: " DEMO_PASSWORD_2; echo

if [ "$DEMO_PASSWORD" != "$DEMO_PASSWORD_2" ]; then
  echo "The demo passwords do not match." >&2; exit 1
fi
unset DEMO_PASSWORD_2
if [ "${#DEMO_PASSWORD}" -lt 12 ] || [ "${#DEMO_PASSWORD}" -gt 128 ]; then
  echo "The demo password must be 12 to 128 characters (server rule)." >&2; exit 1
fi

# Secrets go to Python through its environment only, never on a command line.
API_URL="$API_URL" ADMIN_EMAIL="$ADMIN_EMAIL" ADMIN_PASSWORD="$ADMIN_PASSWORD" DEMO_PASSWORD="$DEMO_PASSWORD" \
  "$PYTHON" -I - <<'PY'
import json, os, sys, urllib.error, urllib.parse, urllib.request

api = os.environ["API_URL"]
host = urllib.parse.urlsplit(api).hostname
if urllib.parse.urlsplit(api).scheme != "http" or host not in ("localhost", "127.0.0.1", "::1"):
    sys.exit("Refusing to run: API is not on localhost.")

admin_email = os.environ["ADMIN_EMAIL"].strip()
admin_password = os.environ.pop("ADMIN_PASSWORD")
demo_password = os.environ.pop("DEMO_PASSWORD")

ROLES = [
    # role, seeded (email, name) from seed-demo.sql, or None
    ("SECURITY_MANAGER",   ("amara.perera@demo.example.com",    "Amara Perera")),
    ("SECURITY_OFFICER",   ("kasun.silva@demo.example.com",     "Kasun Silva")),
    ("IT_ADMINISTRATOR",   ("dilini.fernando@demo.example.com", "Dilini Fernando")),
    ("COMPLIANCE_OFFICER", ("ruwan.jaya@demo.example.com",      "Ruwan Jayasinghe")),
    ("INTERNAL_ASSESSOR",  ("nadee.wick@demo.example.com",      "Nadeesha Wickramasinghe")),
    ("EXECUTIVE_REVIEWER", None),
]

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None   # never follow a redirect away from localhost

opener = urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect)

def call(method, path, body=None, token=None):
    """Returns (status, parsed JSON or None). Never echoes request bodies or tokens."""
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(api + path, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with opener.open(req, timeout=15) as resp:
            raw = resp.read()
            status = resp.status
    except urllib.error.HTTPError as e:
        raw, status = e.read(), e.code
    except urllib.error.URLError as e:
        sys.exit(f"Cannot reach {api}: {e.reason}. Is the backend running?")
    try:
        return status, json.loads(raw) if raw else None
    except ValueError:
        return status, None

def can_sign_in(email):
    status, _ = call("POST", "/api/auth/login", {"email": email, "password": demo_password})
    return status == 200

def list_users(token):
    users, offset = {}, 0
    while True:
        status, page = call("GET", f"/api/admin/users?limit=500&offset={offset}", token=token)
        if status == 403:
            sys.exit("This admin account is not an IT_ADMINISTRATOR.")
        if status != 200 or not isinstance(page, list):
            sys.exit(f"Could not list users (HTTP {status}).")
        for u in page:
            users[u["email"].lower()] = u
        if len(page) < 500:
            return users
        offset += 500

status, body = call("POST", "/api/auth/login", {"email": admin_email, "password": admin_password})
del admin_password
if status == 429:
    sys.exit("Too many failed sign-ins from this address. Wait 15 minutes and try again.")
if status != 200 or not body or "accessToken" not in body:
    sys.exit(f"Admin sign-in failed (HTTP {status}).")
token = body["accessToken"]
users = list_users(token)

def ensure(email, name, role):
    """Returns (ready, note)."""
    u = users.get(email)
    if u is None:
        status, inv = call("POST", "/api/admin/users",
                           {"email": email, "fullName": name, "role": role}, token)
        if status != 201 or not inv or "invitationToken" not in inv:
            return False, f"invite failed (HTTP {status})"
        status, _ = call("POST", "/api/auth/activate",
                         {"token": inv["invitationToken"], "password": demo_password})
        if status != 204:
            return False, f"activate failed (HTTP {status})"
        return True, "invited and activated"
    if u["role"] != role:
        return False, f"exists with role {u['role']}"
    if u["status"] == "INVITED":
        return False, "open invitation from an earlier run; its link is lost"
    if u["status"] == "DISABLED":
        if not u.get("canActivate"):
            return False, "inactive and never activated"
        status, _ = call("POST", f"/api/admin/users/{u['id']}/activate", token=token)
        if status != 200:
            return False, f"reactivate failed (HTTP {status})"
    if can_sign_in(email):
        return True, "already set up"
    return False, "cannot sign in with this demo password"

rows, problems = [], []
for role, seeded in ROLES:
    dedicated = (f"demo.{role.lower().replace('_', '.')}@demo.example.com",
                 "Demo " + role.replace("_", " ").title())
    # A dedicated user from an earlier run comes first, so seeded users without a
    # password do not add a failed sign-in (and rate-limit hits) on every run.
    candidates = [dedicated] if dedicated[0] in users else ([seeded] if seeded else []) + [dedicated]
    for email, name in candidates:
        ready, note = ensure(email, name, role)
        if ready:
            rows.append((email, role, note))
            break
        problems.append(f"{email}: {note}")
    else:
        rows.append(("-", role, "NOT READY"))

w = max(len(r[0]) for r in rows)
print()
print(f"{'EMAIL'.ljust(w)}  {'ROLE'.ljust(18)}  RESULT")
for email, role, note in rows:
    print(f"{email.ljust(w)}  {role.ljust(18)}  {note}")
if problems:
    print("\nSkipped:")
    for p in problems:
        print("  " + p)
sys.exit(0 if all(r[2] != "NOT READY" for r in rows) else 1)
PY
