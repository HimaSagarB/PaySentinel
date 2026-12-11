#!/usr/bin/env python3
"""Format source with pinned Google Java Format; requires Java 21 and registry access once."""
from pathlib import Path
import hashlib
import os
import subprocess
import urllib.request
root = Path(__file__).resolve().parents[1]
jar = root / '.tools/google-java-format-1.28.0.jar'
if not jar.exists():
    jar.parent.mkdir(exist_ok=True)
    urllib.request.urlretrieve('https://repo.maven.apache.org/maven2/com/google/googlejavaformat/google-java-format/1.28.0/google-java-format-1.28.0-all-deps.jar', jar)
if hashlib.sha256(jar.read_bytes()).hexdigest() != '32342e7c1b4600f80df3471da46aee8012d3e1445d5ea1be1fb71289b07cc735':
    raise SystemExit('Formatter checksum mismatch')
java_home = os.environ.get('JAVA_HOME')
candidates = list((root / '.tools').glob('jdk-21*/Contents/Home/bin/java'))
java = str(Path(java_home) / 'bin/java') if java_home else str(candidates[0]) if candidates else 'java'
files = [str(p) for p in (root / 'backend').rglob('*.java') if 'target' not in p.parts]
subprocess.run([java, '-jar', str(jar), '--aosp', '--replace', *files], check=True)
