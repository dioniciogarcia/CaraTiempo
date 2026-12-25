#!/usr/bin/env python3
"""Sign an unsigned APK using the repository secret. Never print the secret."""
import base64, hashlib, json, os, pathlib, re, subprocess, sys, tempfile

def run(argv, **kwargs):
    return subprocess.run(argv, check=True, **kwargs)

def main():
    if len(sys.argv)!=5:
        raise SystemExit("Usage: sign_release.py <unsigned.apk> <signed.apk> <version> <versionCode>")
    unsigned, signed, version, code = sys.argv[1:]
    if not re.fullmatch(r'\d+\.\d+\.\d+',version) or not code.isdigit():
        raise SystemExit("Invalid release version")
    raw=os.environ.pop("CT_SIGNING_BUNDLE","")
    if not raw:
        raise SystemExit("CARATIEMPO_SIGNING_BUNDLE is not configured")
    try:
        bundle=json.loads(raw)
        expected=bundle["sha256"].lower()
        if not re.fullmatch(r'[a-f0-9]{64}',expected) or not 32<=len(bundle["password"])<=128:
            raise ValueError()
        keystore=base64.b64decode(bundle["keystore"],validate=True)
    except (KeyError,TypeError,ValueError):
        raise SystemExit("Invalid signing bundle: restore the original private backup")
    sdk=pathlib.Path(os.environ["ANDROID_HOME"])/"build-tools"/"35.0.0"
    with tempfile.TemporaryDirectory(prefix="ct-sign-",dir=os.environ.get("RUNNER_TEMP")) as directory:
        folder=pathlib.Path(directory)
        key=folder/"release.p12"
        key.write_bytes(keystore);key.chmod(0o600)
        aligned=folder/"aligned.apk"
        run([str(sdk/"zipalign"),"-P","16","-f","4",unsigned,str(aligned)])
        env=dict(os.environ,CT_KS_PASSWORD=bundle["password"])
        run([str(sdk/"apksigner"),"sign","--ks",str(key),"--ks-type","PKCS12","--ks-pass","env:CT_KS_PASSWORD","--key-pass","env:CT_KS_PASSWORD","--out",signed,str(aligned)],env=env)
        verify=run([str(sdk/"apksigner"),"verify","--verbose","--print-certs",signed],capture_output=True,text=True)
        found=re.findall(r"Signer #\d+ certificate SHA-256 digest:\s*([a-fA-F0-9]{64})",verify.stdout)
        if len(found)!=1 or found[0].lower()!=expected:
            pathlib.Path(signed).unlink(missing_ok=True)
            raise SystemExit("Signing certificate mismatch — release blocked")
        run([str(sdk/"zipalign"),"-c","-P","16","4",signed])
    digest=hashlib.file_digest(open(signed,"rb"),"sha256").hexdigest()
    pathlib.Path("CaraTiempo-signing.json").write_text(json.dumps({"version":version,"versionCode":int(code),"signerSha256":expected,"apkSha256":digest},indent=2)+"\n")
    print("Verified release signing certificate:",expected)

if __name__=="__main__":
    main()
