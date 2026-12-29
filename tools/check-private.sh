#!/usr/bin/env bash
# This repository can be read by anyone, history included. This stops keys, service files and real contact data.
#   tools/check-private.sh            the files as they are now
#   tools/check-private.sh --history  every commit as well; run it before a push
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"

files='\.(jks|keystore|p12|p8|pfx|cer|pem|key|mobileprovision|env|sqlite|db|ttf|otf|apk|aab|ipa)$|(^|/)(google-services\.json|GoogleService-Info\.plist|keystore\.properties|local\.properties|\.env[^/]*)$'
# A free font under the Open Font License, with its licence beside it.
free='^ios/Workspace/Look/Outfit/Outfit-(Light|Regular|Medium|SemiBold|Bold)\.ttf$'
# The strings are split so that this file does not find itself.
secrets='-----BEGIN [A-Z ]*PRIVATE'' KEY|gh[pousr]_[A-Za-z0-9]{30,}|github''_pat_[A-Za-z0-9_]{30,}|AIza''[A-Za-z0-9_-]{30,}|AKIA''[A-Z0-9]{16}|xox''[abpr]-[A-Za-z0-9-]{10,}|sk''-[A-Za-z0-9_-]{30,}|eyJ''[A-Za-z0-9_-]{20,}\.[A-Za-z0-9_-]{20,}'
emails='[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)*\.[A-Za-z]{2,}'
paths='/home/u''[0-9]{6,}|/run''/media/'
# `this@Name.member` is Kotlin and no address.
allowed='(^|:)this@[A-Z][A-Za-z]*(\.[A-Za-z]+)+$|@(example\.(com|org)|[A-Za-z0-9.-]*\.example)\b|noreply@|git@github\.com|@[0-9.]+x?\.(png|json)'

failed=0
report() { echo "Found in $1:"; echo "$2" | sed 's/^/  /'; failed=1; }

scan() { # $1 is a commit, or empty for the working tree
    local where=${1:-the files} names found
    names=$( { if [ -n "${1:-}" ]; then git ls-tree -r --name-only "$1"; else git ls-files -co --exclude-standard; fi; } | grep -E "$files" | grep -vE "$free" || true)
    [ -z "$names" ] || report "$where, file that must stay out" "$names"
    # Only the place is printed, never the text: the log is public too.
    if [ -n "${1:-}" ]; then found=$(git grep -I -l -E -e "$secrets" -e "$paths" "$1" -- . || true); else found=$(git grep -I -l --untracked -E -e "$secrets" -e "$paths" -- . || true); fi
    [ -z "$found" ] || report "$where, a key or a server path" "$found"
    if [ -n "${1:-}" ]; then found=$(git grep -I -n -o -E "$emails" "$1" -- . || true); else found=$(git grep -I -n -o --untracked -E "$emails" -- . || true); fi
    found=$(echo "$found" | grep -viE "$allowed" | grep -v '^$' | sed -E 's/:[^:]*$//' | sort -u || true)
    [ -z "$found" ] || report "$where, an email address" "$found"
}

scan ""
if [ "${1:-}" = "--history" ]; then for commit in $(git rev-list --all); do scan "$commit"; done; fi
[ "$failed" = 0 ] && echo "Nothing private found."
exit "$failed"
