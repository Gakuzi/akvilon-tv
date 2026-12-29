#!/usr/bin/env python3
"""High-confidence local scan, not exhaustive personal-data detection."""
import pathlib, re, subprocess, sys
PATTERNS = {
 "private-key": re.compile(rb"-----BEGIN (?:OPENSSH |RSA |EC |DSA |ENCRYPTED )?PRIVATE KEY-----"),
 "github-token": re.compile(rb"\b(?:gh[pousr]_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{40,})\b"),
 "aws-access-key": re.compile(rb"\b(?:AKIA|ASIA)[A-Z0-9]{16}\b"),
 "private-network-ip": re.compile(rb"\b(?:10\.\d{1,3}\.\d{1,3}\.\d{1,3}|192\.168\.\d{1,3}\.\d{1,3}|172\.(?:1[6-9]|2[0-9]|3[01])\.\d{1,3}\.\d{1,3})\b"),
 "local-user-path": re.compile(rb"/(?:Users|home)/[A-Za-z0-9_.-]+/"),
 "private-mcp-gateway": re.compile(rb"https?://mcp-[A-Za-z0-9-]+\.[A-Za-z0-9.-]+\.[A-Za-z]{2,}"),
 "jwt-literal": re.compile(rb"\beyJ[A-Za-z0-9_-]{20,}\.eyJ[A-Za-z0-9_-]{20,}\.[A-Za-z0-9_-]{20,}\b"),
}
DENY_SUFFIX={".apk",".dex",".aab",".jks",".keystore",".p12",".pfx",".ppk"}
def path_rule(name):
 p=pathlib.PurePosixPath(name)
 if p.suffix.lower() in DENY_SUFFIX: return "binary-or-keystore"
 if p.name in {".env","id_rsa","id_ed25519","id_ecdsa"}: return "secret-file"
 if p.name.lower() in {"credentials.json","secrets.json","token.json"}: return "secret-file"
 return None
def scan(name,data):
 r=path_rule(name); found=[r] if r else []
 return found+[k for k,p in PATTERNS.items() if p.search(data)]
def self_test():
 # Assemble fixtures at runtime so the test source itself does not contain a token.
 assert scan("x.txt",b"-----BEGIN "+b"PRIVATE KEY-----")==["private-key"]
 assert scan("x.txt",b"gh"+"p_".encode()+b"x"*36)==["github-token"]
 assert scan("x.txt",b"AK"+"IA".encode()+b"X"*16)==["aws-access-key"]
 assert scan("foo.apk",b"")==["binary-or-keystore"]
 assert scan(".env",b"")==["secret-file"]
 assert scan(".env.example",b"PASSWORD=example")==[]
 assert scan("fixtures/sample.txt",b"synthetic-data")==[]
 assert scan("x.txt",b"10."+b"1.2.3")==["private-network-ip"]
 assert scan("x.txt",b"/Users/"+b"example/secret")==["local-user-path"]
 assert scan("fixture.txt",b"192.0.2.1 127.0.0.1")==[]
 assert scan("x.txt",b"https://"+b"mcp-"+b"example.example.invalid")==["private-mcp-gateway"]
 print("PASS 11 privacy scan fixtures")
def main():
 if "--self-test" in sys.argv:self_test();return 0
 paths=subprocess.check_output(["git","ls-files","-z"]).decode("utf-8").split("\0");bad=[]
 for name in paths:
  if not name:continue
  p=pathlib.Path(name)
  if p.is_symlink():bad.append((name,"unreviewed-symlink"));continue
  if not p.is_file():continue
  # Scans whole tracked tree; logs only rule and path, never matched secret.
  for r in scan(name,p.read_bytes()):bad.append((name,r))
 for name,r in bad:print(f"BLOCKED {r}: {name}",file=sys.stderr)
 print(f"privacy gate: {len(bad)} finding(s); manual personal-data/third-party review also required")
 return 1 if bad else 0
if __name__=="__main__":sys.exit(main())
