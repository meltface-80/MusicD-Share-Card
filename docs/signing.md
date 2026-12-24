# Turning on updates over the top

Android refuses to install an APK over one signed with a **different**
certificate. All it says is *App not installed* — no reason, nothing in a log
anybody will see.

Without the signing key CI has nothing to sign a release with, so on the default
branch it publishes nothing: the build goes red on **Publish the APK into dist/**
and says the secret is missing, and the version already published stays where it
is. If that happens the two values below have gone from the repository's settings.
Put the same two back and run the workflow again.

**The key has already been made.** All that is left is pasting two values into
the repository settings. Nothing needs to be installed and nothing needs to be
run.

## The one thing to do

**Settings → Secrets and variables → Actions → New repository secret**, twice:

| Name | Value |
| --- | --- |
| `SHARECARD_KEYSTORE_BASE64` | the contents of the `SHARECARD_KEYSTORE_BASE64.txt` file you were given — one long line, no spaces and no line breaks |
| `SHARECARD_KEYSTORE_PASSWORD` | the 32-character password you were given |

That is the whole change. The workflow already looks for exactly these names and
publishes the signed APK on the next build.

Keep a copy of both somewhere safe — a password manager, not this repository.
They are the only copy of the key, and losing them means everybody with the app
installed has to uninstall before they can install again.

## What is already done

- **The keystore.** EC secp256r1, alias `sharecard`, `CN=MusicD Share Card`,
  valid until January 2054. A certificate that expires is a certificate that
  ends updates, so it is deliberately long-lived.
- **The pin.** `tools/release-key.sha256` already holds that certificate's
  fingerprint, so from the first signed build CI **fails** anything signed with
  a different key. That check is skipped while the secret is unset, so
  committing it early costs nothing.

## If a new key is ever needed

```bash
keytool -genkeypair -v \
  -keystore sharecard-release.jks \
  -storetype PKCS12 \
  -alias sharecard \
  -keyalg EC -groupname secp256r1 \
  -validity 10000 \
  -dname "CN=MusicD Share Card, O=Music Duck"

base64 -w0 sharecard-release.jks                # Linux
base64 -i sharecard-release.jks | tr -d '\n'    # macOS
```

`-alias sharecard` matters — it is what `app/build.gradle.kts` looks for. Then
replace both secrets, and replace the fingerprint in `tools/release-key.sha256`
with the new one (`keytool -list -v` prints it as SHA256; lower-case it and
remove the colons). Everybody reinstalls once.
