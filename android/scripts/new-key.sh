#!/usr/bin/env bash
# Makes the key that signs the app's releases, once, on your own computer, and gives it to
# GitHub Actions. Needs openssl and gh (signed in as an admin of the repository).
#
#   android/scripts/new-key.sh
#
# Keep the folder it leaves: phones only accept an update signed with the same key, and
# GitHub never gives a secret back.
set -euo pipefail
umask 077

repo=CarregaErvilhas/CaboSolto
environment=android-release
folder="${1:-$HOME/cabosolto-android-key}"

for tool in openssl gh; do
  command -v "$tool" > /dev/null || { echo "Install $tool first." >&2; exit 1; }
done
gh auth status > /dev/null || { echo "Run: gh auth login" >&2; exit 1; }
if [ -e "$folder" ]; then
  echo "$folder already exists. It may hold the app's key: I won't touch it." >&2
  exit 1
fi

# Only the tags of the app's releases may use the environment.
gh api -X PUT "repos/$repo/environments/$environment" --input - > /dev/null <<'JSON'
{"deployment_branch_policy": {"protected_branches": false, "custom_branch_policies": true}}
JSON
# If GitHub can't say whether there is a key, set -e stops here: never replace one by mistake.
secrets=$(gh secret list -R "$repo" -e "$environment")
if grep -q '^ANDROID_KEYSTORE[[:space:]]' <<< "$secrets"; then
  echo "GitHub already has the app's key. With another one, nobody could update: stopping here." >&2
  exit 1
fi
policies="repos/$repo/environments/$environment/deployment-branch-policies"
allowed=$(gh api "$policies" --jq '.branch_policies[] | select(.type == "tag") | .name')
if ! grep -qxF 'android-v*' <<< "$allowed"; then
  gh api -X POST "$policies" -f name='android-v*' -f type=tag > /dev/null
fi

mkdir "$folder"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
openssl rand -hex 24 | tr -d '\n' > "$folder/password.txt"
openssl req -x509 -newkey rsa:4096 -sha256 -days 18250 -nodes \
  -subj "/O=O Carro Eletrico/CN=Cabo Solto" -keyout "$work/key.pem" -out "$work/cert.pem" 2> /dev/null
# The older encryption is the one both macOS's openssl and Java understand. The password
# is random and long, so it doesn't weaken the file.
openssl pkcs12 -export -name cabosolto -inkey "$work/key.pem" -in "$work/cert.pem" \
  -keypbe PBE-SHA1-3DES -certpbe PBE-SHA1-3DES -macalg sha1 \
  -passout "file:$folder/password.txt" -out "$folder/cabosolto.p12"
openssl x509 -in "$work/cert.pem" -outform DER | openssl dgst -sha256 | sed 's/.*= *//' | tr -d '\n' > "$folder/certificate-sha256.txt"

openssl base64 -A -in "$folder/cabosolto.p12" | gh secret set ANDROID_KEYSTORE -R "$repo" -e "$environment"
gh secret set ANDROID_KEYSTORE_PASSWORD -R "$repo" -e "$environment" < "$folder/password.txt"
gh variable set ANDROID_CERT_SHA256 -R "$repo" -e "$environment" < "$folder/certificate-sha256.txt"

cat <<END

Done: GitHub can sign releases. Certificate SHA-256: $(cat "$folder/certificate-sha256.txt")

Now, before the first release:
  1. Save the files in $folder in your password manager, and a copy somewhere else.
  2. Check you can open them from there, then delete the folder.
Without this key there are no more updates: everyone would have to uninstall the app.
END
