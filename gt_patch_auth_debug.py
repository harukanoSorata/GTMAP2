p = "/opt/egtbox/gt/server/internal/httpapi/mqtt_webhooks.go"
s = open(p, encoding="utf-8").read()
s = s.replace('import (\n\t"encoding/base64"\n\t"strings"\n', 'import (\n\t"encoding/base64"\n\t"log"\n\t"strings"\n')
old = 'if s.cfg.MQTTUsername != "" && req.Username == s.cfg.MQTTUsername {\n\t\tif req.Password == s.cfg.MQTTPassword {'
new = 'if s.cfg.MQTTUsername != "" && req.Username == s.cfg.MQTTUsername {\n\t\tlog.Printf("emqx auth service: username=%q clientid=%q password_len=%d", req.Username, req.ClientID, len(req.Password))\n\t\tif req.Password == s.cfg.MQTTPassword {'
assert old in s, "target not found"
s = s.replace(old, new)
open(p, "w", encoding="utf-8").write(s)
print("patched auth debug log")
