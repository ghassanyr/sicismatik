#!/bin/sh
# Prints a signed RS256 token, which PocketBase's own JavaScript can't make.
#   sign-jwt.sh <header json> <claims json> <private key file>
b64() { openssl base64 -A | tr '+/' '-_' | tr -d '='; }
input="$(printf %s "$1" | b64).$(printf %s "$2" | b64)"
signature="$(printf %s "$input" | openssl dgst -sha256 -sign "$3" | b64)"
[ -n "$signature" ] || exit 1
printf '%s.%s' "$input" "$signature"
