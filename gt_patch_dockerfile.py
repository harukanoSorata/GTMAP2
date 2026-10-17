p = "/opt/egtbox/gt/server/Dockerfile"
s = open(p).read()
s = s.replace("RUN go mod download", "ENV GOPROXY=https://goproxy.cn,direct\nRUN go mod download")
open(p, "w").write(s)
print(open(p).read())
