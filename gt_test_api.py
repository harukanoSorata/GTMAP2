import json, urllib.request
base = "http://127.0.0.1:8080"
for path, body in [
    ("/api/gt/health", None),
    ("/api/gt/admin/auth/login", {"username":"admin","password":"GtAdmin!rkUoex5VttjkKKBA"}),
]:
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(base+path, data=data, headers={"Content-Type":"application/json"})
    try:
        r = urllib.request.urlopen(req, timeout=10)
        print(path, r.status, r.read().decode())
    except urllib.error.HTTPError as e:
        print(path, e.code, e.read().decode())
