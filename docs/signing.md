# Signing survix releases

Android only installs an update over an app signed with the **same key**. survix 0.1.0 was signed
with a temporary key; from 0.2.0 on, every release is signed with one permanent key. Losing that
key means no update can ever be installed over survix again: keep it, and its passwords, in two
safe places (a password manager and an offline copy).

## Create the key (once)

On a trusted computer with a JDK:

```sh
keytool -genkeypair -v -keystore survix-release.jks -alias survix \
  -keyalg RSA -keysize 4096 -validity 36500 \
  -dname "CN=Helix, O=Helix, C=FR"
```

`keytool` asks for a keystore password and a key password. Never commit the `.jks` file.

## Give it to GitHub Actions

```sh
base64 -w0 survix-release.jks > survix-release.jks.b64      # macOS: base64 -i survix-release.jks
gh secret set SURVIX_KEYSTORE_BASE64 -R org-helix/survix < survix-release.jks.b64
gh secret set SURVIX_KEYSTORE_PASSWORD -R org-helix/survix
gh secret set SURVIX_KEY_ALIAS -R org-helix/survix --body survix
gh secret set SURVIX_KEY_PASSWORD -R org-helix/survix
rm survix-release.jks.b64
```

Then pin the certificate, so a release signed with any other key is never published:

```sh
keytool -list -v -keystore survix-release.jks -alias survix | grep SHA256
gh variable set SURVIX_CERT_SHA256 -R org-helix/survix --body "<the SHA256 value>"
```

## What the release workflow does

- A published release (a `v*` tag, or a manual run with a version) **fails** when the four secrets
  are missing, instead of falling back to a temporary key.
- After building, it prints the APK's certificate and, when `SURVIX_CERT_SHA256` is set, refuses
  an APK signed with another one.
- A build-only manual run still works without the secrets; that APK is signed with the debug key
  and is never published.

## Moving from 0.1.0

The 0.1.0 APK was signed with the temporary key, so 0.2.0 cannot be installed over it. The 0.2.0
release notes tell people to export everything first (**⋮ → Export all**, which also saves the
responses), uninstall, install 0.2.0 and import the file back. This happens once.
