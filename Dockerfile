FROM node:24-alpine3.21 AS web
WORKDIR /usr/src/paisa
COPY package.json package-lock.json* ./
RUN npm install
COPY . .
RUN npm run build

FROM golang:1.24-alpine3.21 AS go
WORKDIR /usr/src/paisa
RUN apk --no-cache add sqlite gcc g++
COPY go.mod go.sum ./
RUN go mod download && go mod verify
COPY . .
COPY --from=web /usr/src/paisa/web/static ./web/static
ARG PAISA_VERSION=0.8.8.1
RUN VERSION="${PAISA_VERSION#v}" && CGO_ENABLED=1 go build -ldflags="-X github.com/ananthakumaran/paisa/internal/version.Version=${VERSION}"

FROM alpine:3.21
RUN apk --no-cache add ca-certificates ledger tzdata
WORKDIR /root/
COPY --from=go /usr/src/paisa/paisa /usr/bin
EXPOSE 7500
CMD ["paisa", "serve", "--host", "0.0.0.0"]
