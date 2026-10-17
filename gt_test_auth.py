import json, subprocess, urllib.request
ip = subprocess.check_output("sudo docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' gt-platform-gt-server-1", shell=True).decode().strip()
print("container ip", ip)
for pw in ["pfC4eo8YyIFJA0N7m4pTvWnYKBBEIh9Bclf4S19NPi4x", "wrong"]:
    body = json.dumps({"clientid":"gt-server","username":"gt-server","password":pw}).encode()
    req = urllib.request.Request("http://"+ip+":8080/mqtt/auth", data=body, headers={"Content-Type":"application/json"})
    try:
        print(pw, urllib.request.urlopen(req, timeout=5).read().decode())
    except Exception as e:
        print("ERR", e)
