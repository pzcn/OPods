"""One-time OPods bootstrap. Run on a trusted machine with Python 3, JDK 21 and gh."""
import base64
import hashlib
import os
from pathlib import Path
import secrets
import subprocess

REPO = "pzcn/OPods"
FINGERPRINT = "OBUDS_CERT_SHA256"
KEY_NAMES = {"OBUDS_KEYSTORE", "OBUDS_STORE_PASSWORD", "OBUDS_KEY_PASSWORD", "OBUDS_KEY_ALIAS"}
ROOT = Path.home() / ".obuds-signing"
STORE = ROOT / "obuds.p12"
PASSWORD = ROOT / "password.txt"


def run(*args, data=None, env=None):
    return subprocess.run(args, input=data, stdout=subprocess.PIPE, check=True, env=env).stdout


def certificate(password):
    return run("keytool", "-exportcert", "-keystore", str(STORE),
               "-alias", "obuds", "-storepass:env", "OBUDS_PASS",
               env=dict(os.environ, OBUDS_PASS=password))


def generate():
    ROOT.mkdir(mode=0o700, exist_ok=True)
    if not STORE.exists() and not PASSWORD.exists():
        password = secrets.token_urlsafe(36)
        with PASSWORD.open("x", encoding="ascii") as f:
            f.write(password)
        run("keytool", "-genkeypair", "-storetype", "PKCS12", "-keystore", str(STORE),
            "-alias", "obuds", "-dname", "CN=OPods", "-keyalg", "RSA", "-keysize", "4096",
            "-validity", "15000", "-storepass:env", "OBUDS_PASS",
            env=dict(os.environ, OBUDS_PASS=password))
    password = PASSWORD.read_text(encoding="ascii").strip()
    fingerprint = hashlib.sha256(certificate(password)).hexdigest()
    return password, fingerprint


def main():
    os.umask(0o077)
    names = set(run("gh", "api", "--paginate", f"repos/{REPO}/actions/secrets",
                    "--jq", ".secrets[].name").decode().splitlines())
    pinned = run("gh", "api", "--paginate", f"repos/{REPO}/actions/variables",
                 "--jq", '.variables[] | select(.name == "OBUDS_CERT_SHA256") | .value').decode().strip()
    if "OBUDS_KEYSTORE" in names:
        raise SystemExit("Signing already configured. Refusing to replace the existing key.")
    if (pinned or names & KEY_NAMES) and not (pinned and STORE.exists() and PASSWORD.exists()):
        raise SystemExit("Existing signing settings found. Restore the original backup first.")
    password, fingerprint = generate()
    if pinned and pinned.lower() != fingerprint:
        raise SystemExit("Certificate mismatch. No signing configuration changed.")
    print("Certificate SHA-256:", fingerprint, flush=True)
    # Pin first and activate last. Incomplete setup cannot publish with a different key.
    if not pinned:
        run("gh", "variable", "set", FINGERPRINT, "-R", REPO, data=fingerprint.encode())
    for name, value in [
        ("OBUDS_KEY_ALIAS", b"obuds"),
        ("OBUDS_STORE_PASSWORD", password.encode()),
        ("OBUDS_KEY_PASSWORD", password.encode()),
        ("OBUDS_KEYSTORE", base64.b64encode(STORE.read_bytes())),
    ]:
        run("gh", "secret", "set", name, "-R", REPO, data=value)
        print("Configured", name, flush=True)
    print("Protect the backup in", ROOT, "and keep the password separately.")


if __name__ == "__main__":
    main()
