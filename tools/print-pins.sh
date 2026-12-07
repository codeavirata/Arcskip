#!/usr/bin/env bash
# Prints the public-key pin (sha256/BASE64, the format of arcskip.leaderboardPins) of every certificate a server presents.
#   tools/print-pins.sh arcskip-leaderboard.<you>.workers.dev
# Run it on an ordinary network (not behind a TLS-inspecting proxy), or you will pin the proxy. Pin the leaf and the issuing CA.
set -eu
host="${1:?usage: print-pins.sh HOST [PORT]}"
port="${2:-443}"
tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT
openssl s_client -connect "$host:$port" -servername "$host" -showcerts </dev/null 2>/dev/null \
  | awk -v d="$tmp" '/BEGIN CERTIFICATE/{n++; f=d "/c" n ".pem"} n{print > f} /END CERTIFICATE/{close(f)}'
for f in "$tmp"/c*.pem; do
  subj="$(openssl x509 -in "$f" -noout -subject | sed 's/^subject= *//')"
  pin="$(openssl x509 -in "$f" -pubkey -noout | openssl pkey -pubin -outform der | openssl dgst -sha256 -binary | base64)"
  printf 'sha256/%s   %s\n' "$pin" "$subj"
done
