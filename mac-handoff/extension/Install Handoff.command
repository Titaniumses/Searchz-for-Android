#!/bin/sh
set -eu
umask 077

fail() { printf '%s\n' "$1" >&2; exit 1; }
folder=$(CDPATH= cd -P -- "$(dirname -- "$0")" && pwd -P)
host=app.searchbridge.handoff
host_folder=${SEARCH_HANDOFF_MANIFEST_DIR:-"$HOME/Library/Application Support/Google/Chrome/NativeMessagingHosts"}
manifest="$host_folder/$host.json"
shim="$folder/native-host"
# Search uses the first 16 bytes of SHA-256 over the canonical unpacked path.
identifier=$(printf %s "$folder" | /usr/bin/shasum -a 256 | /usr/bin/cut -c1-32 | LC_ALL=C /usr/bin/tr 0123456789abcdef abcdefghijklmnop)
origin="chrome-extension://$identifier/"

case "${1:-}" in
  --remove)
    if [ ! -e "$manifest" ] && [ ! -L "$manifest" ]; then
      printf 'Searchz Handoff has no registered host here.\n'
      exit 0
    fi
    registered_path=$(/usr/bin/plutil -extract path raw -o - -- "$manifest" 2>/dev/null || true)
    registered_origin=$(/usr/bin/plutil -extract allowed_origins.0 raw -o - -- "$manifest" 2>/dev/null || true)
    [ "$registered_path" = "$shim" ] && [ "$registered_origin" = "$origin" ] ||
      fail 'The registered host belongs to another copy. Use that copy to remove it.'
    /bin/rm -- "$manifest"
    printf 'Removed the local Handoff host registration. You can now remove the extension in Search.\n'
    exit 0
    ;;
  '') ;;
  *) fail 'Usage: Install Handoff.command [--remove]' ;;
esac

[ -x "$shim" ] || fail 'The Searchz Handoff host launcher is missing from this folder.'
[ -x "$folder/support/SearchHandoffHost" ] || fail 'The local Handoff helper is missing. Extract the complete extension folder from the archive.'
[ ! -L "$manifest" ] || fail 'The existing host manifest is a symbolic link. Remove it before installing.'
/bin/mkdir -p -- "$host_folder"
temporary=$(/usr/bin/mktemp "$host_folder/.search-handoff.XXXXXXXX")
trap '/bin/rm -f -- "$temporary"' EXIT
/usr/bin/plutil -create xml1 -- "$temporary"
/usr/bin/plutil -insert name -string "$host" -- "$temporary"
/usr/bin/plutil -insert description -string 'Searchz Handoff local bridge' -- "$temporary"
/usr/bin/plutil -insert path -string "$shim" -- "$temporary"
/usr/bin/plutil -insert type -string stdio -- "$temporary"
/usr/bin/plutil -insert allowed_origins -json "[\"$origin\"]" -- "$temporary"
/usr/bin/plutil -convert json -r -- "$temporary"
/bin/mv -f -- "$temporary" "$manifest"
printf 'Registered Searchz Handoff. In Search, open Settings → Extensions → Load an unpacked extension, then choose this folder:\n%s\n' "$folder"
