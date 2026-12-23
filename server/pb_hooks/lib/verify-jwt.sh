#!/bin/sh
# Succeeds when an RS256 signature was made by the owner of a certificate, which PocketBase's own
# JavaScript can't check. It gets a hash instead of the token, because other users of this machine
# can see what a command is started with.
#   verify-jwt.sh <sha256 of the signed part, in hex> <signature, base64url> <certificate>
set -e
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
case $((${#2} % 4)) in 2) pad='==' ;; 3) pad='=' ;; *) pad='' ;; esac
printf %s "$1" | perl -ne 'print pack "H*", $_' > "$dir/hash"
printf '%s%s' "$2" "$pad" | tr '_-' '/+' | openssl base64 -d -A > "$dir/signature"
printf %s "$3" | openssl x509 -pubkey -noout > "$dir/key"
openssl pkeyutl -verify -pubin -inkey "$dir/key" -in "$dir/hash" -sigfile "$dir/signature" \
  -pkeyopt rsa_padding_mode:pkcs1 -pkeyopt digest:sha256 > /dev/null 2>&1
