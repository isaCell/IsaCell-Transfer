#!/usr/bin/env python3
"""Compila IsaCell Transfer sin Gradle. Variables: D8_JAR, KEY_PASS; opcionales ANDROID_JAR, AAPT_JAR (android.jar API 29+) y KEYSTORE."""
import glob, os, shutil, subprocess, sys, zipfile
os.chdir(os.path.dirname(os.path.abspath(__file__)))
run = lambda *c: subprocess.run(c, check=True)
jar = os.environ.get('ANDROID_JAR', '/usr/lib/android-sdk/platforms/android-23/android.jar')
res_jar = os.environ.get('AAPT_JAR', jar)   # API 29 o más nueva, para los atributos del manifiesto
d8 = os.environ.get('D8_JAR') or sys.exit('Define D8_JAR (ruta a r8.jar)')
password = os.environ.get('KEY_PASS') or sys.exit('Define KEY_PASS')
key = os.environ.get('KEYSTORE', 'transfer.jks')
zx = 'lib/zxing-core.jar'
for d in ('cls', 'dex', 'gen', 'out'):
    shutil.rmtree(d, ignore_errors=True); os.makedirs(d)
run('aapt', 'package', '-f', '-m', '-J', 'gen', '-M', 'AndroidManifest.xml', '-S', 'res', '-I', res_jar, '-F', 'out/base.apk')
run('javac', '-nowarn', '-encoding', 'utf8', '--release', '8', '-cp', jar + os.pathsep + zx, '-d', 'cls',
    *glob.glob('src/**/*.java', recursive=True), *glob.glob('gen/**/*.java', recursive=True))
run('java', '-cp', d8, 'com.android.tools.r8.D8', '--release', '--min-api', '21', '--lib', jar, '--output', 'dex',
    *glob.glob('cls/**/*.class', recursive=True), zx)
with zipfile.ZipFile('out/base.apk', 'a') as z:
    z.write('dex/classes.dex', 'classes.dex', zipfile.ZIP_DEFLATED)
run('zipalign', '-f', '-p', '4', 'out/base.apk', 'out/aligned.apk')
if not os.path.exists(key):
    run('keytool', '-genkeypair', '-keystore', key, '-storepass', password, '-keypass', password, '-alias', 'isacell',
        '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10000', '-dname', 'CN=IsaCell Transfer')
run('apksigner', 'sign', '--ks', key, '--ks-pass', 'pass:' + password, '--out', 'out/IsaCell-Transfer.apk', 'out/aligned.apk')
run('apksigner', 'verify', 'out/IsaCell-Transfer.apk')
