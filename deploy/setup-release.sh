#!/bin/bash
# Makes the key that signs the release of the app, and asks for the settings of the release. Run it in your own terminal:
#   deploy/setup-release.sh
# A second run keeps what is already there and asks only for what is missing.
set -euo pipefail
umask 077
folder=$HOME/.jobhunter2
key=$folder/release.p12
settings=${GRADLE_USER_HOME:-$HOME/.gradle}/gradle.properties

mkdir -p "$folder" "$(dirname "$settings")"
touch "$settings"
# It has the password of the key.
chmod 600 "$settings"
# The last line may have no end, and ours would grow onto it.
if [ -n "$(tail -c 1 "$settings")" ]; then echo >> "$settings"; fi

read_setting() { sed -n "s|^$1=||p" "$settings" | tail -n 1; }

if [ -z "$(read_setting jobhunterKeyFile)" ]; then
  if [ -e "$key" ]; then
    echo "$key is already there, but $settings does not know its password. Bring back the settings, or move the key away." >&2
    exit 1
  fi
  password=$(openssl rand -hex 32)
  # In the environment and not in the command: every program on the computer can read commands.
  KEY_PASSWORD=$password keytool -genkeypair -keystore "$key" -storetype PKCS12 -storepass:env KEY_PASSWORD \
    -alias release -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=JobHunter"
  printf 'jobhunterKeyFile=%s\njobhunterKeyPassword=%s\n' "$key" "$password" >> "$settings"
fi

# Asks for a setting that is not there yet: name, pattern of a good value, question.
ask() {
  if [ -n "$(read_setting "$1")" ]; then return; fi
  value=
  while [[ ! $value =~ $2 ]]; do
    read -rp "$3: " value
    value=${value//[[:space:]]/}
  done
  echo "$1=$value" >> "$settings"
}
ask jobhunterServerUrl '^https://[^/]+$' "The address of the server, for example https://203.0.113.7"
ask googleClientId '^[^@]+\.apps\.googleusercontent\.com$' "The client id of the type \"Web application\" in Google Cloud"

echo
echo "Ready. The settings are in $settings"
echo "Google Cloud needs this number of the key (docs/RELEASE.md):"
KEY_PASSWORD=$(read_setting jobhunterKeyPassword) keytool -list -v -keystore "$(read_setting jobhunterKeyFile)" -storepass:env KEY_PASSWORD \
  -alias release | grep SHA1
