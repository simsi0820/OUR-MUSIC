"""One-time owner-side setup. Requires Python 3, GitHub CLI, and JDK 17+."""
import base64
import getpass
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys

REPO = "simsi0820/OUR-MUSIC"
ALIAS = "ourmusic"
KEY = Path.home() / ".our-music-signing" / "our-music.p12"
PREFIX = "OUR_MUSIC_"

def run(args, **kw):
    return subprocess.run(args, check=True, **kw)

def main():
    gh = shutil.which("gh")
    candidates = [shutil.which("keytool")]
    if os.environ.get("JAVA_HOME"):
        candidates.append(str(Path(os.environ["JAVA_HOME"]) / "bin" / "keytool.exe"))
    candidates.append(str(Path(os.environ.get("ProgramFiles", r"C:\Program Files")) / "Android" / "Android Studio" / "jbr" / "bin" / "keytool.exe"))
    kt = next((x for x in candidates if x and Path(x).is_file()), None)
    if not gh or not kt:
        sys.exit("Install GitHub CLI and JDK 17 (or Android Studio), then run again.")
    if subprocess.run([gh, "auth", "status", "--hostname", "github.com"]).returncode:
        run([gh, "auth", "login", "--hostname", "github.com", "--web"])
    def gh_json(args):
        return json.loads(run([gh, *args, "--repo", REPO], capture_output=True).stdout)
    variables = {x["name"]: x["value"] for x in gh_json(["variable", "list", "--json", "name,value"])}
    secrets = {x["name"] for x in gh_json(["secret", "list", "--json", "name"])}
    fingerprint = variables.get(PREFIX + "CERT_SHA256", "")
    if not KEY.exists() and (fingerprint or any(x.startswith(PREFIX) for x in secrets)):
        sys.exit("Existing signing configuration detected. Restore the original signing key rather than generate another.")
    if not KEY.exists():
        print("This creates a NEW signing identity. It cannot update APKs signed by other keys.")
        print("If you have an existing release key, stop and use it instead.")
        if input("Create a new identity for this app? [yes/no] ").strip().lower() != "yes":
            return
    password = getpass.getpass("Keystore password (at least 12 characters): ")
    if len(password) < 12:
        sys.exit("Password too short.")
    env = dict(os.environ, OUR_LOCAL_STORE_PASSWORD=password)
    if not KEY.exists():
        if password != getpass.getpass("Confirm password: "):
            sys.exit("Passwords do not match.")
        KEY.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
        run([kt, "-genkeypair", "-storetype", "PKCS12", "-keystore", str(KEY),
             "-alias", ALIAS, "-keyalg", "RSA", "-keysize", "3072",
             "-validity", "10000", "-dname", "CN=OUR MUSIC, O=OUR MUSIC",
             "-storepass:env", "OUR_LOCAL_STORE_PASSWORD", "-keypass:env", "OUR_LOCAL_STORE_PASSWORD"], env=env)
    cert = run([kt, "-exportcert", "-keystore", str(KEY), "-alias", ALIAS,
                "-storepass:env", "OUR_LOCAL_STORE_PASSWORD"], env=env, capture_output=True).stdout
    digest = hashlib.sha256(cert).hexdigest()
    if fingerprint and fingerprint.lower() != digest:
        sys.exit("Certificate mismatch. Existing signing identity was not changed.")
    if not fingerprint and any(x.startswith(PREFIX) for x in secrets):
        sys.exit("Unpinned signing configuration detected. Review it before replacing any secrets.")
    if not fingerprint:
        run([gh, "variable", "set", PREFIX+"CERT_SHA256", "--repo", REPO], input=digest.encode())
    for name, data in {
        "KEYSTORE_B64": base64.b64encode(KEY.read_bytes()),
        "STORE_PASSWORD": password.encode(),
        "KEY_ALIAS": ALIAS.encode(),
        "KEY_PASSWORD": password.encode(),
    }.items():
        run([gh, "secret", "set", PREFIX+name, "--repo", REPO], input=data)
    print("Certificate SHA256:", digest)
    print("Back up your encrypted keystore and password securely:", KEY)
    run([gh, "workflow", "run", "android.yml", "--ref", "main", "--repo", REPO])
    print("Build requested. Check https://github.com/" + REPO + "/actions")

if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError:
        sys.exit("A required command failed. Check permissions or credentials and rerun; do not create another key.")
