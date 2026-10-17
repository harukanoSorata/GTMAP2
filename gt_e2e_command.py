import json, time, re, subprocess, urllib.request, urllib.error

BASE = "http://127.0.0.1:8080"
DEVICE_SN = "MPN25LJ0P0643050P"
DEVICE_TOKEN = "GT_6D067E2673C4D2778E1CDE3604AAA9F7C0146825BC5C93B2"

def call(method, path, body=None, token=None):
    data = None if body is None else json.dumps(body).encode()
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(BASE + path, data=data, headers=headers, method=method)
    try:
        r = urllib.request.urlopen(req, timeout=10)
        return r.status, json.loads(r.read().decode())
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read().decode())

status, login = call("POST", "/api/gt/app/auth/login", {"username":"kayjoe_e2e","password":"Kayjoe123!"})
print("login", status, login)
token = login.get("data", {}).get("token")
status, bind = call("POST", "/api/gt/app/tbox/bind", {"moduleSn": DEVICE_SN}, token)
print("bind", status, bind)
device_id = bind.get("data", {}).get("id") if status < 400 else None
if not device_id:
    # already bound, fetch devices
    status, devices = call("GET", "/api/gt/app/devices", None, token)
    print("devices", status, devices)
    for d in devices.get("data", []):
        if d.get("moduleSn") == DEVICE_SN:
            device_id = d["id"]
            break
print("using device_id", device_id)

sub = subprocess.Popen([
    "mosquitto_sub", "-h", "127.0.0.1", "-p", "1883",
    "-u", DEVICE_TOKEN, "-i", DEVICE_SN,
    "-t", "devices/command/%s/+" % DEVICE_SN,
    "-C", "1", "-W", "25", "-v"
], stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)

time.sleep(2)
status, cmd = call("POST", "/api/gt/app/devices/%s/commands" % device_id, {"method":"getStatus","params":{},"clientRequestId":"e2e-cmd-1"}, token)
print("command create", status, cmd)
command_id = cmd.get("data", {}).get("commandId") if status < 400 else None
out, err = sub.communicate(timeout=30)
print("device sub rc", sub.returncode)
print("device sub out", out)
print("device sub err", err)

m = re.search(r"/devices/command/[^/]+/([^ ]+) (.*)", out)
if m and status < 400:
    message_id = m.group(1)
    print("message_id", message_id)
    resp = json.dumps({"result":0,"message":"success","method":"getStatus","data":{"ok":True}})
    pub = subprocess.run([
        "mosquitto_pub", "-h", "127.0.0.1", "-p", "1883",
        "-u", DEVICE_TOKEN, "-i", DEVICE_SN,
        "-t", "devices/command/response/" + message_id,
        "-m", resp, "-q", "1"
    ], capture_output=True, text=True, timeout=15)
    print("response pub rc", pub.returncode, pub.stderr)
    time.sleep(2)
    st, status_resp = call("GET", "/api/gt/app/commands/" + command_id, None, token)
    print("command status", st, status_resp)
