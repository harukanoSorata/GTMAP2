import subprocess, time, json
sn = "MPN25LJ0P0643050P"
device_token = "GT_6D067E2673C4D2778E1CDE3604AAA9F7C0146825BC5C93B2"
service_pw = "pfC4eo8YyIFJA0N7m4pTvWnYKBBEIh9Bclf4S19NPi4x"
sub = subprocess.Popen([
    "mosquitto_sub","-h","127.0.0.1","-p","1883","-u",device_token,"-i",sn,
    "-t","devices/command/%s/+" % sn,"-C","1","-W","12","-v","-d"
], stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
time.sleep(2)
payload = json.dumps({"method":"ping","params":{}})
pub = subprocess.run([
    "mosquitto_pub","-h","127.0.0.1","-p","1883","-u","gt-server","-P",service_pw,"-i","gt-server-test",
    "-t","devices/command/%s/test-manual" % sn,"-m",payload,"-q","1","-d"
], capture_output=True, text=True, timeout=15)
print("pub rc", pub.returncode)
print("pub stdout", pub.stdout)
print("pub stderr", pub.stderr)
out, err = sub.communicate(timeout=15)
print("sub rc", sub.returncode)
print("sub stdout", out)
print("sub stderr", err)
