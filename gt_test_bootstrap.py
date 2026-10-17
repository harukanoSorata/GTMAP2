import json, urllib.request
body = {
  "moduleSn": "MPN25LJ0P0643050P",
  "moduleImei": "863405084853339",
  "moduleModel": "EG800K",
  "moduleModelDetail": "EG800KCNGC",
  "moduleFw": "test-fw",
  "simIccidFull": "898604010260028836"
}
req = urllib.request.Request("http://127.0.0.1:8080/api/gt/device/bootstrap", data=json.dumps(body).encode(), headers={"Content-Type":"application/json","X-GT-Bootstrap-Secret":"ZRPUuCvAHkyqLXcwWXxkAqAxPkFCk7r47tXsE3cK0Vgx"})
r = urllib.request.urlopen(req, timeout=10)
print(r.status, r.read().decode())
