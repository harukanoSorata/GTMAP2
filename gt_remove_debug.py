p = "/opt/egtbox/gt/server/internal/httpapi/mqtt_webhooks.go"
s = open(p, encoding="utf-8").read()
s = s.replace('\t"log"\n', '')
s = s.replace('\t\tlog.Printf("emqx auth service: username=%q clientid=%q password_len=%d", req.Username, req.ClientID, len(req.Password))\n', '')
open(p, "w", encoding="utf-8").write(s)
print("removed debug auth logging")
