FROM golang:1.23-alpine AS builder
WORKDIR /src
ENV GOPROXY=https://goproxy.cn,direct
ENV CGO_ENABLED=0

COPY go.mod go.sum* ./
RUN if [ -f go.sum ]; then go mod download; fi
COPY *.go ./
RUN go build -mod=readonly -ldflags="-s -w" -o /out/mju-go-api .

FROM alpine:3.20
RUN apk add --no-cache ca-certificates tzdata
ENV TZ=Asia/Shanghai
WORKDIR /app
COPY --from=builder /out/mju-go-api /app/mju-go-api
EXPOSE 8080
ENTRYPOINT ["/app/mju-go-api"]
